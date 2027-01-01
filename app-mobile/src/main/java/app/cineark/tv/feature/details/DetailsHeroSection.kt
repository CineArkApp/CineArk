package app.cineark.tv.feature.details

import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ManageSearch
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.exoplayer.ExoPlayer
import app.cineark.tv.core.media.ClearLogoTone
import app.cineark.tv.core.model.isDolbyVisionRange
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveAdaptiveDetailsHeroMinHeight
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkSuccess
import app.cineark.tv.core.ui.theme.CineArkSurfaceElevated
import app.cineark.tv.core.ui.theme.CineArkTextBody
import app.cineark.tv.core.ui.theme.DolbyVisionRangeBadge
import app.cineark.tv.core.ui.theme.DolbyVisionSplitBadge
import app.cineark.tv.core.ui.theme.DvBadgeSize
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.feature.home.DashboardHeroTrailerView
import app.cineark.tv.feature.home.LocalCardMenuAnchorRegistry
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.buildHeroCreditsLines
import app.cineark.tv.feature.server.buildHeroLiveVersionSpec
import app.cineark.tv.feature.server.formatAudioTrackCapsuleLabel
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import kotlinx.coroutines.launch

internal val DetailsSideMargin = 56.dp
internal val DetailsGlassBg = CineArkGlassHighlight
internal val DetailsGlassBorder = CineArkGlassBorderStrong
internal val DetailsAccentGold = ArkAccentGold
internal val DetailsBgBrush = Brush.verticalGradient(
    colors = listOf(CineArkSurfaceElevated, ArkBgDeep),
)
internal val DetailsLeftScrimBrush = Brush.horizontalGradient(
    colorStops = arrayOf(
        0f to ArkBgDeep.copy(alpha = 0.92f),
        0.44f to ArkBgDeep.copy(alpha = 0.72f),
        0.74f to ArkBgDeep.copy(alpha = 0.21f),
        1f to Color.Transparent,
    ),
)
internal val DetailsBottomScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0f to Color.Transparent,
        0.55f to ArkBgDeep.copy(alpha = 0.60f),
        1f to ArkBgDeep.copy(alpha = 0.96f),
    ),
)
internal val DetailsTrailerTopScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0f to ArkBgDeep.copy(alpha = 0.96f),
        0.48f to ArkBgDeep.copy(alpha = 0.82f),
        0.72f to ArkBgDeep.copy(alpha = 0.38f),
        1f to Color.Transparent,
    ),
)
internal val DetailsTrailerBottomScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0f to Color.Transparent,
        0.42f to ArkBgDeep.copy(alpha = 0.44f),
        1f to ArkBgDeep.copy(alpha = 0.90f),
    ),
)
internal val DetailsCreditsCornerScrimBrush = Brush.horizontalGradient(
    colorStops = arrayOf(
        0f to Color.Transparent,
        0.35f to ArkBgDeep.copy(alpha = 0.46f),
        1f to ArkBgDeep.copy(alpha = 0.74f),
    ),
)
internal val DetailsMobileVerticalScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0f to ArkBgDeep.copy(alpha = 0.46f),
        0.18f to ArkBgDeep.copy(alpha = 0.28f),
        0.36f to ArkBgDeep.copy(alpha = 0.78f),
        0.52f to ArkBgDeep.copy(alpha = 0.96f),
        0.68f to ArkBgDeep,
        1f to ArkBgDeep,
    ),
)
internal val DetailsPillShape = RoundedCornerShape(50)
internal val DetailsCardShape10 = RoundedCornerShape(10.dp)
internal val DetailsFocusScaleSpec = tween<Float>(durationMillis = 130, easing = FastOutSlowInEasing)

@Composable
internal fun BoxScope.DetailsBackdropLayer(
    backdrop: String?,
    ambientColor: Color,
    scrollState: ScrollState,
    onBackdropGlowColor: (Color?) -> Unit,
    activeTrailerPlayer: ExoPlayer? = null,
    backdropAlpha: Float = 1f,
) {
    // 底层自动播放背景预告片（首帧渲染就绪后由上方剧照淡出显露，暗角遮罩始终保持在上方）
    if (activeTrailerPlayer != null) {
        DashboardHeroTrailerView(
            player = activeTrailerPlayer,
            modifier = Modifier.fillMaxSize(),
        )
    }
    // 整屏高清背景剧照（静帧顶部通透，不压暗亮色海报）
    if (backdrop != null && backdropAlpha > 0.01f) {
        AsyncImage(
            model = backdrop,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            onSuccess = { success ->
                ImagePaletteExtractor.cacheFromCoilImageAsync(backdrop, success.result.image)
                onBackdropGlowColor(ImagePaletteExtractor.peekCachedColor(backdrop))
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = backdropAlpha },
        )
    }
    val backdropProfile = LocalArkUiProfile.current
    val isPortraitMobileBackdrop = backdropProfile.isMobileLayout && !backdropProfile.isLandscape
    val trailerScrimAlpha = (1f - backdropAlpha).coerceIn(0f, 1f)
    if (isPortraitMobileBackdrop) {
        // 手机竖屏垂向暗角渐层：保留上部剧照氛围，进入操作区与选集前平滑过渡到纯深色底
        Box(
            Modifier
                .fillMaxSize()
                .background(DetailsMobileVerticalScrimBrush),
        )
    } else {
        // 横屏/平板：左侧映画暗角 + 底部柔和渐层
        Box(
            Modifier
                .fillMaxSize()
                .background(DetailsLeftScrimBrush),
        )
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(320.dp)
                .background(DetailsBottomScrimBrush),
        )
        // 预告片专属上下遮罩：仅在预告片播起淡入时叠加，柔化黑边与硬字幕
        if (trailerScrimAlpha > 0.01f) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(144.dp)
                    .graphicsLayer { alpha = trailerScrimAlpha }
                    .background(DetailsTrailerTopScrimBrush),
            )
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(148.dp)
                    .graphicsLayer { alpha = trailerScrimAlpha }
                    .background(DetailsTrailerBottomScrimBrush),
            )
        }
    }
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

internal fun formatDetailsCrossServerOriginLabel(
    detailServer: MediaServer?,
    activeServer: MediaServer?,
): String? {
    if (detailServer == null || activeServer == null) return null
    if (detailServer.id == activeServer.id) return null
    val name = detailServer.name.trim().takeIf { it.isNotEmpty() } ?: return null
    return "来自 $name"
}

internal fun combineDetailsEyebrowText(
    eyebrowText: String?,
    crossServerOriginLabel: String?,
): String? {
    val base = eyebrowText?.trim()?.takeIf { it.isNotEmpty() }
    val origin = crossServerOriginLabel?.trim()?.takeIf { it.isNotEmpty() }
    return when {
        base != null && origin != null -> "$base · $origin"
        base != null -> base
        origin != null -> origin
        else -> null
    }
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
    hasExplicitAudioSelection: Boolean = false,
    hasMultiVersion: Boolean,
    hasMultiAudio: Boolean,
    currentWatchingEpisode: LibraryItem?,
    detailsPreviewEpisode: LibraryItem?,
    hasExplicitEpisodeSelection: Boolean = false,
    hasEpisodes: Boolean,
    isFavorite: Boolean,
    isPlayed: Boolean,
    showCrossServerPanel: Boolean,
    versionDropdownExpanded: Boolean = false,
    audioDropdownExpanded: Boolean = false,
    isCompactMobile: Boolean,
    sideMargin: Dp,
    playFocus: FocusRequester,
    specRowFocus: FocusRequester,
    versionCapsuleFocus: FocusRequester,
    audioCapsuleFocus: FocusRequester,
    crossServerButtonFocus: FocusRequester,
    overviewBoxFocus: FocusRequester,
    onHeroFocusChanged: (Boolean) -> Unit,
    onOpenMediaInfo: () -> Unit,
    onOpenOverviewReader: () -> Unit,
    onOpenVersionPanel: () -> Unit,
    onOpenAudioPanel: () -> Unit,
    onPlay: (MediaVersion?, MediaAudioTrack?) -> Unit,
    onToggleFavorite: () -> Unit,
    onTogglePlayed: () -> Unit,
    onOpenCrossServer: () -> Unit,
    onJumpDownToEpisodes: () -> Unit,
    crossServerOriginLabel: String? = null,
    onPlayFromStart: (MediaVersion?, MediaAudioTrack?) -> Unit = { ver, audio -> onPlay(ver, audio) },
) {
    val profile = LocalArkUiProfile.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val anchorRegistry = LocalCardMenuAnchorRegistry.current
    val isPortraitCompact = isCompactMobile && !profile.isLandscape
    val isShortLandscapePhone = profile.isPhone && profile.isLandscape
    val compactLogoWidth = (profile.windowWidthDp * 0.45f).dp.coerceIn(148.dp, 200.dp)
    val adaptiveHeroMinHeight = if (isPortraitCompact) {
        resolveAdaptiveDetailsHeroMinHeight(profile)
    } else {
        minOf(
            resolveAdaptiveDetailsHeroMinHeight(profile),
            (profile.windowHeightDp - 16).coerceAtLeast(260).dp,
        )
    }

    val splitSpecs = remember(activeVersion, activeAudio, hasExplicitAudioSelection, mediaOwner, item, hasMultiVersion) {
        buildDetailsSplitSpecBadges(
            activeVersion = activeVersion,
            activeAudio = if (hasExplicitAudioSelection) activeAudio else null,
            mediaOwner = mediaOwner,
            item = item,
            hasMultiVersion = hasMultiVersion,
        )
    }
    val showVersionChip = hasMultiVersion && activeVersion != null
    val showAudioChip = hasMultiAudio && activeAudio != null
    val hasAnySwitchableChip = showVersionChip || showAudioChip
    val hasLiveSpecBar = hasAnySwitchableChip || splitSpecs.videoBadges.isNotEmpty() || splitSpecs.audioBadge != null

    val capsuleTitleHints = remember(displayTitle, item?.name, item?.originalTitle, item?.seriesName, md?.title, md?.originalTitle) {
        listOfNotNull(
            displayTitle,
            item?.name,
            item?.originalTitle,
            item?.seriesName,
            md?.title,
            md?.originalTitle,
        )
    }
    val capsuleYear = item?.year ?: md?.year
    val liveVersionSpec = remember(activeVersion, capsuleTitleHints, capsuleYear) {
        activeVersion?.let { buildHeroLiveVersionSpec(it, capsuleTitleHints, capsuleYear) }
    }

    // 首屏 Hero 区按屏幕高度自适应（竖屏不浪费首屏空间，横屏手机与平板完整容纳单行操作栏）
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = adaptiveHeroMinHeight)
            .onFocusChanged { onHeroFocusChanged(it.hasFocus) },
    ) {
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(
                    when {
                        isPortraitCompact -> 1f
                        isShortLandscapePhone -> 0.66f
                        else -> 0.60f
                    },
                )
                .padding(
                    start = sideMargin,
                    end = if (isPortraitCompact) sideMargin else 24.dp,
                    top = when {
                        isPortraitCompact -> rememberCompactTopSafePadding(extra = 58.dp)
                        isShortLandscapePhone -> rememberCompactTopSafePadding(extra = 50.dp)
                        else -> 28.dp
                    },
                    bottom = when {
                        isPortraitCompact -> 18.dp
                        isShortLandscapePhone -> 14.dp
                        else -> 26.dp
                    },
                ),
            verticalArrangement = Arrangement.Bottom,
        ) {
            if (!crossServerOriginLabel.isNullOrBlank()) {
                DetailsGlassBadge(text = crossServerOriginLabel)
                Spacer(Modifier.height(8.dp))
            }

            // 透明 ClearLogo 暗色检测：暗灰单色图纯白着色，极暗彩图回退文本标题
            val logoUrl = item?.logoUrl?.trim()?.takeIf { it.isNotEmpty() }
            var logoFailed by remember(item?.id, logoUrl) { mutableStateOf(false) }
            var logoTone by remember(item?.id, logoUrl) {
                mutableStateOf(ClearLogoToneCache.peek(logoUrl) ?: ClearLogoTone.NORMAL)
            }
            if (logoUrl != null && !logoFailed && logoTone != ClearLogoTone.FALLBACK_TEXT) {
                val logoRequest = remember(context, logoUrl) {
                    ImageRequest.Builder(context)
                        .data(logoUrl)
                        .allowHardware(false)
                        .build()
                }
                AsyncImage(
                    model = logoRequest,
                    contentDescription = displayTitle,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart,
                    colorFilter = if (logoTone == ClearLogoTone.TINT_WHITE) {
                        ColorFilter.tint(Color.White, BlendMode.SrcIn)
                    } else null,
                    onSuccess = { success ->
                        if (ClearLogoToneCache.peek(logoUrl) == null) {
                            scope.launch {
                                logoTone = ClearLogoToneCache.analyzeFromCoilImage(logoUrl, success.result.image)
                            }
                        }
                    },
                    onError = { logoFailed = true },
                    modifier = Modifier
                        .width(if (isPortraitCompact || isShortLandscapePhone) compactLogoWidth else 290.dp)
                        .height(
                            when {
                                isShortLandscapePhone -> 38.dp
                                isPortraitCompact -> 44.dp
                                else -> 74.dp
                            },
                        ),
                )
            } else {
                Text(
                    text = displayTitle,
                    style = if (isPortraitCompact || isShortLandscapePhone) {
                        MaterialTheme.typography.headlineLarge
                    } else {
                        MaterialTheme.typography.headlineLarge.copy(
                            fontSize = 34.sp,
                            lineHeight = 40.sp,
                        )
                    },
                    fontWeight = FontWeight.Bold,
                    color = ArkTextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 多源评分徽章行（按设置页勾选来源显示：豆瓣 / IMDb / TMDB / 烂番茄 / Bangumi / 媒体库）
            if (ratingBadges.isNotEmpty()) {
                Spacer(Modifier.height(if (isShortLandscapePhone) 6.dp else 10.dp))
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
                Spacer(
                    Modifier.height(
                        when {
                            isShortLandscapePhone -> 5.dp
                            ratingBadges.isNotEmpty() -> 8.dp
                            else -> 10.dp
                        },
                    ),
                )
                Text(
                    text = metaTextLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = CineArkTextBody,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 剧情简介（存在简介时展示，仅在实际被截断溢出时显示「展开全文 ›」并可点击展开全文阅读浮层）
            if (overview != null) {
                Spacer(Modifier.height(if (isShortLandscapePhone) 6.dp else 10.dp))
                var ovFocused by remember { mutableStateOf(false) }
                var overviewTruncated by remember(overview, isShortLandscapePhone) { mutableStateOf(false) }
                Column(
                    modifier = Modifier
                        .clip(DetailsCardShape10)
                        .background(if (ovFocused) ArkFocusBg else Color.Transparent)
                        .border(
                            width = if (ovFocused) 1.5.dp else 0.dp,
                            color = if (ovFocused) CineArkGoldLight else Color.Transparent,
                            shape = DetailsCardShape10,
                        )
                        .then(
                            if (overviewTruncated) {
                                Modifier
                                    .focusRequester(overviewBoxFocus)
                                    .onFocusChanged { f -> ovFocused = f.isFocused || f.hasFocus }
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) { onOpenOverviewReader() }
                            } else {
                                Modifier
                            },
                        )
                        .padding(horizontal = if (ovFocused) 10.dp else 0.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = overview,
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                        color = if (ovFocused) Color.White else CineArkTextBody,
                        maxLines = if (isShortLandscapePhone) 2 else 3,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { result -> overviewTruncated = result.hasVisualOverflow },
                    )
                    if (overviewTruncated) {
                        Text(
                            text = "展开全文 ›",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (ovFocused) CineArkGoldLight else ArkTextSecondary,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }

            // 活规格栏（简介下方、主操作栏上方：片源与音轨均紧贴芯片就地下拉，尾部按钮进原媒体详情页）
            if (hasLiveSpecBar) {
                Spacer(Modifier.height(if (isShortLandscapePhone) 8.dp else 12.dp))
                if (hasAnySwitchableChip) {
                    var versionChipCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                    var audioChipCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                    val specBarContent: @Composable () -> Unit = {
                        if (showVersionChip && liveVersionSpec != null) {
                            DetailsLiveVersionChip(
                                spec = liveVersionSpec,
                                expanded = versionDropdownExpanded,
                                onClick = {
                                    anchorRegistry?.lastAnchorCoordinates = versionChipCoords
                                    anchorRegistry?.lastAnchorBoundsInWindow =
                                        versionChipCoords?.takeIf { it.isAttached }?.boundsInWindow()
                                    onOpenVersionPanel()
                                },
                                modifier = Modifier
                                    .onGloballyPositioned { coords -> versionChipCoords = coords }
                                    .focusRequester(versionCapsuleFocus),
                            )
                        } else {
                            splitSpecs.videoBadges.forEach { spec ->
                                when {
                                    spec is DetailsSpecBadgeItem.DolbyVision -> DolbyVisionSplitBadge(
                                        dvProfile = spec.profile,
                                        size = DvBadgeSize.DETAILS,
                                        modifier = Modifier.height(28.dp),
                                    )
                                    spec is DetailsSpecBadgeItem.Plain && isDolbyVisionRange(spec.text) -> DolbyVisionRangeBadge(
                                        videoRange = spec.text,
                                        size = DvBadgeSize.DETAILS,
                                        modifier = Modifier.height(28.dp),
                                    )
                                    spec is DetailsSpecBadgeItem.Plain -> DetailsGlassBadge(text = spec.text, height = 28.dp)
                                }
                            }
                        }

                        if (showAudioChip && activeAudio != null) {
                            DetailsLiveAudioChip(
                                text = formatAudioTrackCapsuleLabel(activeAudio),
                                expanded = audioDropdownExpanded,
                                onClick = {
                                    anchorRegistry?.lastAnchorCoordinates = audioChipCoords
                                    anchorRegistry?.lastAnchorBoundsInWindow =
                                        audioChipCoords?.takeIf { it.isAttached }?.boundsInWindow()
                                    onOpenAudioPanel()
                                },
                                modifier = Modifier
                                    .onGloballyPositioned { coords -> audioChipCoords = coords }
                                    .focusRequester(audioCapsuleFocus),
                            )
                        } else if (!splitSpecs.audioBadge.isNullOrBlank()) {
                            DetailsGlassBadge(text = splitSpecs.audioBadge, height = 28.dp)
                        }

                        DetailsMediaInfoIconChip(
                            onClick = onOpenMediaInfo,
                            modifier = Modifier.focusRequester(specRowFocus),
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        specBarContent()
                    }
                } else {
                    // 单片源 + 单音轨退化态：整行合并为单一入口，点击直接打开原媒体详情页
                    val subtleHintTint = ArkTextPrimary.copy(alpha = 0.56f)
                    val specClickableModifier = Modifier
                        .clip(DetailsCardShape10)
                        .focusRequester(specRowFocus)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onOpenMediaInfo() }
                        .padding(vertical = 4.dp)
                    val readOnlyContent: @Composable () -> Unit = {
                        splitSpecs.videoBadges.forEach { spec ->
                            when {
                                spec is DetailsSpecBadgeItem.DolbyVision -> DolbyVisionSplitBadge(
                                    dvProfile = spec.profile,
                                    size = DvBadgeSize.DETAILS,
                                )
                                spec is DetailsSpecBadgeItem.Plain && isDolbyVisionRange(spec.text) -> DolbyVisionRangeBadge(
                                    videoRange = spec.text,
                                    size = DvBadgeSize.DETAILS,
                                )
                                spec is DetailsSpecBadgeItem.Plain -> DetailsGlassBadge(text = spec.text)
                            }
                        }
                        if (!splitSpecs.audioBadge.isNullOrBlank()) {
                            DetailsGlassBadge(text = splitSpecs.audioBadge)
                        }
                        Row(
                            modifier = Modifier.height(26.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            DetailsSpecDetailIcon(
                                tint = subtleHintTint,
                                modifier = Modifier.size(16.dp),
                            )
                            DetailsSpecChevronIcon(
                                tint = subtleHintTint,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    FlowRow(
                        modifier = specClickableModifier,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        readOnlyContent()
                    }
                }
                Spacer(Modifier.height(if (isShortLandscapePhone) 10.dp else 14.dp))
            } else {
                Spacer(Modifier.height(if (isShortLandscapePhone) 12.dp else 16.dp))
            }

            // 高反差操作栏：竖屏两行排布（通栏主按钮 + 等宽居中带统一文案圆钮），横屏/平板单行排布
            val playLabel = resolveDetailsPlayButtonLabel(
                item = item,
                currentWatchingEpisode = currentWatchingEpisode,
                detailsPreviewEpisode = detailsPreviewEpisode,
                explicitlySelectedEpisode = hasExplicitEpisodeSelection,
            )
            val hasResumeProgress = hasDetailsResumeProgress(
                item = item,
                currentWatchingEpisode = currentWatchingEpisode,
                detailsPreviewEpisode = detailsPreviewEpisode,
            )
            val favLabel = if (isFavorite) "取消收藏" else "收藏"
            val playedLabel = if (isPlayed) "标为未看" else "标为已看"
            val actionBarModifier = if (hasEpisodes) {
                Modifier.onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown) {
                        onJumpDownToEpisodes()
                        true
                    } else false
                }
            } else Modifier

            if (isPortraitCompact) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = actionBarModifier.fillMaxWidth(),
                ) {
                    DetailsPrimaryPill(
                        text = playLabel,
                        onClick = { onPlay(activeVersion, if (hasExplicitAudioSelection) activeAudio else null) },
                        enabled = item != null,
                        highContrastPrimary = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(playFocus),
                    )
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (hasResumeProgress) {
                            DetailsIconButton(
                                icon = Icons.Rounded.Replay,
                                contentDescription = "从头播放",
                                bottomLabel = "从头播放",
                                modifier = Modifier.weight(1f),
                                onClick = { onPlayFromStart(activeVersion, if (hasExplicitAudioSelection) activeAudio else null) },
                            )
                        }
                        DetailsIconButton(
                            icon = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            contentDescription = favLabel,
                            activeTint = if (isFavorite) CineArkError else null,
                            bottomLabel = favLabel,
                            modifier = Modifier.weight(1f),
                            onClick = onToggleFavorite,
                        )
                        DetailsIconButton(
                            icon = if (isPlayed) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                            contentDescription = playedLabel,
                            activeTint = if (isPlayed) CineArkSuccess else null,
                            bottomLabel = playedLabel,
                            modifier = Modifier.weight(1f),
                            onClick = onTogglePlayed,
                        )
                        DetailsIconButton(
                            icon = Icons.AutoMirrored.Filled.ManageSearch,
                            contentDescription = "其它片源",
                            activeTint = if (showCrossServerPanel) DetailsAccentGold else null,
                            bottomLabel = "其它片源",
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(crossServerButtonFocus),
                            onClick = onOpenCrossServer,
                        )
                    }
                }
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = actionBarModifier,
                ) {
                    DetailsPrimaryPill(
                        text = playLabel,
                        onClick = { onPlay(activeVersion, if (hasExplicitAudioSelection) activeAudio else null) },
                        enabled = item != null,
                        highContrastPrimary = true,
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .focusRequester(playFocus),
                    )
                    if (hasResumeProgress) {
                        DetailsIconButton(
                            icon = Icons.Rounded.Replay,
                            contentDescription = "从头播放",
                            modifier = Modifier.align(Alignment.CenterVertically),
                            onClick = { onPlayFromStart(activeVersion, if (hasExplicitAudioSelection) activeAudio else null) },
                        )
                    }
                    DetailsIconButton(
                        icon = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = favLabel,
                        activeTint = if (isFavorite) CineArkError else null,
                        modifier = Modifier.align(Alignment.CenterVertically),
                        onClick = onToggleFavorite,
                    )
                    DetailsIconButton(
                        icon = if (isPlayed) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                        contentDescription = playedLabel,
                        activeTint = if (isPlayed) CineArkSuccess else null,
                        modifier = Modifier.align(Alignment.CenterVertically),
                        onClick = onTogglePlayed,
                    )
                    DetailsIconButton(
                        icon = Icons.AutoMirrored.Filled.ManageSearch,
                        contentDescription = "其它片源",
                        activeTint = if (showCrossServerPanel) DetailsAccentGold else null,
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .focusRequester(crossServerButtonFocus),
                        onClick = onOpenCrossServer,
                    )
                }
            }
        }

        // 右下角极简主创呼应（横屏与平板：完整词条拼接零省略号 + 轻暗底衬保可读）
        if (!isPortraitCompact) {
            val creditLines = remember(item, md) { buildHeroCreditsLines(item = item, md = md) }
            if (creditLines.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .fillMaxWidth(0.36f)
                        .background(DetailsCreditsCornerScrimBrush)
                        .padding(
                            start = 24.dp,
                            end = sideMargin,
                            top = 12.dp,
                            bottom = if (isShortLandscapePhone) 18.dp else 30.dp,
                        ),
                    contentAlignment = Alignment.BottomEnd,
                ) {
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        creditLines.forEach { line ->
                            CreditMiniRow(label = line.label, value = line.value)
                        }
                    }
                }
            }
        }
    }
}
