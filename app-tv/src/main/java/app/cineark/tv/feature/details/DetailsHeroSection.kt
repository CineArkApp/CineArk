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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.exoplayer.ExoPlayer
import app.cineark.tv.core.media.ClearLogoTone
import app.cineark.tv.core.model.isDolbyVisionRange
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
import app.cineark.tv.core.ui.theme.TrackedFocusRequester
import app.cineark.tv.core.ui.theme.trackedFocusRequester
import app.cineark.tv.feature.home.DashboardHeroTrailerView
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
        0f to ArkBgDeep.copy(alpha = 0.95f),
        0.24f to ArkBgDeep.copy(alpha = 0.88f),
        0.44f to ArkBgDeep.copy(alpha = 0.74f),
        0.60f to ArkBgDeep.copy(alpha = 0.50f),
        0.76f to ArkBgDeep.copy(alpha = 0.22f),
        0.90f to ArkBgDeep.copy(alpha = 0.05f),
        1f to Color.Transparent,
    ),
)
internal val DetailsBottomScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0f to Color.Transparent,
        0.28f to ArkBgDeep.copy(alpha = 0.16f),
        0.55f to ArkBgDeep.copy(alpha = 0.54f),
        0.80f to ArkBgDeep.copy(alpha = 0.84f),
        1f to ArkBgDeep.copy(alpha = 0.97f),
    ),
)
internal val DetailsTrailerTopScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0f to ArkBgDeep.copy(alpha = 0.94f),
        0.30f to ArkBgDeep.copy(alpha = 0.76f),
        0.58f to ArkBgDeep.copy(alpha = 0.44f),
        0.82f to ArkBgDeep.copy(alpha = 0.14f),
        1f to Color.Transparent,
    ),
)
internal val DetailsTrailerBottomScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0f to Color.Transparent,
        0.25f to ArkBgDeep.copy(alpha = 0.16f),
        0.52f to ArkBgDeep.copy(alpha = 0.48f),
        0.78f to ArkBgDeep.copy(alpha = 0.78f),
        1f to ArkBgDeep.copy(alpha = 0.92f),
    ),
)
private val DetailsReadableTextShadow = Shadow(
    color = Color.Black.copy(alpha = 0.65f),
    offset = Offset(0f, 1f),
    blurRadius = 6f,
)
internal val DetailsPillShape = RoundedCornerShape(50)
internal val DetailsCardShape10 = RoundedCornerShape(10.dp)
internal val DetailsFocusScaleSpec = tween<Float>(durationMillis = 130, easing = FastOutSlowInEasing)

internal const val DETAILS_HERO_MOVIE_BELOW_RESERVE_DP = 94f
internal const val DETAILS_HERO_SERIES_SINGLE_ROW_RESERVE_DP = 100f
internal const val DETAILS_HERO_SERIES_SPLIT_ROW_RESERVE_DP = 148f
internal const val DETAILS_HERO_MOVIE_BOTTOM_PADDING_DP = 44f
internal const val DETAILS_HERO_SERIES_SINGLE_ROW_BOTTOM_PADDING_DP = 42f
internal const val DETAILS_HERO_SERIES_SPLIT_ROW_BOTTOM_PADDING_DP = 22f

/**
 * TV 端首屏 Hero 自适应最小高度（全部基于归一化 viewportHeight，跨 DPI 等比一致）：
 * - 电影（下方演职员行自带 14dp 顶距 + 26dp 标题 + 16dp 列表顶距 = 56dp）：预留 94dp → 头像克制露头 ~38dp（28%）；
 * - 剧集 1 行选集头（自带 6dp 顶距 + 42dp 选集头 + 14dp 行顶距 = 62dp）：预留 100dp → 16:9 剧照卡露头 ~38dp（25%）；
 * - 剧集 2 行选集头（多季多分段胶囊，总头高约 116dp）：预留 148dp → 剧照卡露头 ~32dp（21%），
 *   极端超长简介或大字体下靠外层 heightIn(min = ...) 自然弹性撑开保护顶部不压顶。
 */
internal fun resolveTvDetailsHeroMinHeight(
    viewportHeight: Dp,
    splitBucketsToSecondRow: Boolean,
    hasEpisodes: Boolean = false,
): Dp {
    val belowReserve = when {
        splitBucketsToSecondRow -> DETAILS_HERO_SERIES_SPLIT_ROW_RESERVE_DP.dp
        hasEpisodes -> DETAILS_HERO_SERIES_SINGLE_ROW_RESERVE_DP.dp
        else -> DETAILS_HERO_MOVIE_BELOW_RESERVE_DP.dp
    }
    return (viewportHeight - belowReserve).coerceIn(388.dp, 560.dp)
}

/** 解耦左侧信息重心与底部露头：通过独立底部呼吸留白将片名/简介/播放胶囊上移，填补左上空旷同时保持播放键基线稳定。 */
internal fun resolveTvDetailsHeroContentBottomPadding(
    hasEpisodes: Boolean,
    splitBucketsToSecondRow: Boolean,
): Dp = when {
    splitBucketsToSecondRow -> DETAILS_HERO_SERIES_SPLIT_ROW_BOTTOM_PADDING_DP.dp
    hasEpisodes -> DETAILS_HERO_SERIES_SINGLE_ROW_BOTTOM_PADDING_DP.dp
    else -> DETAILS_HERO_MOVIE_BOTTOM_PADDING_DP.dp
}

@Composable
internal fun BoxScope.DetailsBackdropLayer(
    backdrop: String?,
    ambientColor: Color,
    scrollState: ScrollState,
    onBackdropGlowColor: (Color?) -> Unit,
    activeTrailerPlayer: ExoPlayer? = null,
    backdropAlpha: Float = 1f,
    scrimAlpha: Float = 1f,
) {
    // 底层自动播放背景预告片（首帧渲染就绪后由上方剧照淡出显露，暗角遮罩在沉浸态平滑淡退）
    if (activeTrailerPlayer != null) {
        DashboardHeroTrailerView(
            player = activeTrailerPlayer,
            modifier = Modifier.fillMaxSize(),
        )
    }
    // 整屏高清背景剧照（进页保持顶部通透，不压暗亮色海报）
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
    // 左侧映画暗角渐变（保主标题与简介极高对比度；沉浸预告片态平滑淡退）
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = scrimAlpha }
            .background(DetailsLeftScrimBrush),
    )
    // 底部柔和暗渐层
    Box(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .height(320.dp)
            .graphicsLayer { alpha = scrimAlpha }
            .background(DetailsBottomScrimBrush),
    )
    // 预告片专属上下遮罩：仅在预告片淡入显露（1f - backdropAlpha）时平滑叠入，柔化 2.39:1 黑边与硬字幕
    val trailerScrimAlpha = ((1f - backdropAlpha) * scrimAlpha).coerceIn(0f, 1f)
    if (trailerScrimAlpha > 0.01f) {
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(148.dp)
                .graphicsLayer { alpha = trailerScrimAlpha }
                .background(DetailsTrailerTopScrimBrush),
        )
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(156.dp)
                .graphicsLayer { alpha = trailerScrimAlpha }
                .background(DetailsTrailerBottomScrimBrush),
        )
    }
    // 向下滚动时在绘制阶段平滑压暗并融入动态主色氛围底（零组合态整页重组）。
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                val dim = (scrollState.value / 160.dp.toPx()).coerceIn(0f, 1f)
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
    hasEpisodes: Boolean,
    splitBucketsToSecondRow: Boolean = false,
    heroMinHeight: Dp,
    isFavorite: Boolean,
    isPlayed: Boolean,
    showCrossServerPanel: Boolean,
    isCompactMobile: Boolean,
    sideMargin: Dp,
    playFocus: TrackedFocusRequester,
    specRowFocus: TrackedFocusRequester,
    versionCapsuleFocus: TrackedFocusRequester,
    audioCapsuleFocus: TrackedFocusRequester,
    crossServerButtonFocus: TrackedFocusRequester,
    overviewBoxFocus: TrackedFocusRequester,
    onHeroFocusChanged: (Boolean) -> Unit,
    onPlayButtonFocusChanged: (Boolean) -> Unit = {},
    shouldBlockHeroUpToSpec: () -> Boolean = { false },
    onOpenMediaInfo: () -> Unit,
    onOpenOverviewReader: () -> Unit,
    onOpenVersionPanel: () -> Unit,
    onOpenAudioPanel: () -> Unit,
    onPlay: (MediaVersion?, MediaAudioTrack?) -> Unit,
    onToggleFavorite: () -> Unit,
    onTogglePlayed: () -> Unit,
    onOpenCrossServer: () -> Unit,
    onJumpDownToEpisodes: () -> Unit,
    onPrepareLeaveHeroDown: () -> Unit = {},
    crossServerOriginLabel: String? = null,
    onPlayFromStart: (MediaVersion?, MediaAudioTrack?) -> Unit = { ver, audio -> onPlay(ver, audio) },
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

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
    val firstLiveSpecFocusTarget: FocusRequester? = when {
        showVersionChip -> versionCapsuleFocus.requester
        showAudioChip -> audioCapsuleFocus.requester
        hasLiveSpecBar -> specRowFocus.requester
        else -> null
    }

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

    val contentBottomPadding = resolveTvDetailsHeroContentBottomPadding(
        hasEpisodes = hasEpisodes,
        splitBucketsToSecondRow = splitBucketsToSecondRow,
    )
    val contentTopPadding = if (splitBucketsToSecondRow) 18.dp else 22.dp
    val creditsBottomPadding = (contentBottomPadding - 2.dp).coerceAtLeast(22.dp)

    // 首屏 Hero 区按视口与下方内容结构自适应留白，左侧独立上移、底部克制露出 ~25% 演职员/分集卡片
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = heroMinHeight)
            .onFocusChanged { onHeroFocusChanged(it.hasFocus) },
    ) {
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.60f)
                .padding(
                    start = sideMargin,
                    end = 24.dp,
                    top = contentTopPadding,
                    bottom = contentBottomPadding,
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
                        .width(290.dp)
                        .height(74.dp),
                )
            } else {
                Text(
                    text = displayTitle,
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontSize = 34.sp,
                        lineHeight = 40.sp,
                    ),
                    fontWeight = FontWeight.Bold,
                    color = ArkTextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 多源评分徽章行（预留最小高度槽位，避免异步评分到达导致标题整体跳动 ~64px）
            if (ratingBadges.isNotEmpty() || item != null) {
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier.heightIn(min = 24.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (ratingBadges.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ratingBadges.forEach { badge ->
                                DetailsSourceRatingBadge(badge = badge)
                            }
                        }
                    }
                }
            }

            // 年份 · 时长 · 类型 · 分级
            if (metaTextLine.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = metaTextLine,
                    style = MaterialTheme.typography.bodyMedium.copy(shadow = DetailsReadableTextShadow),
                    color = CineArkTextBody,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 剧情简介（仅在 3 行实际截断溢出时允许聚焦并展示「展开全文 ›」，避免短简介产生无效焦点停靠）
            var overviewTruncated by remember(overview) { mutableStateOf(false) }
            if (overview != null) {
                Spacer(Modifier.height(10.dp))
                var ovFocused by remember(overview) { mutableStateOf(false) }
                Column(
                    modifier = Modifier
                        .clip(DetailsCardShape10)
                        .background(if (overviewTruncated && ovFocused) ArkFocusBg else Color.Transparent)
                        .border(
                            width = if (overviewTruncated && ovFocused) 2.dp else 0.dp,
                            color = if (overviewTruncated && ovFocused) CineArkGoldLight else Color.Transparent,
                            shape = DetailsCardShape10,
                        )
                        .then(
                            if (overviewTruncated) {
                                Modifier
                                    .trackedFocusRequester(overviewBoxFocus)
                                    .onFocusChanged { f -> ovFocused = f.isFocused || f.hasFocus }
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                        when (ev.key) {
                                            Key.DirectionDown -> {
                                                val target = firstLiveSpecFocusTarget
                                                    ?: if (item != null) playFocus.requester else crossServerButtonFocus.requester
                                                runCatching { target.requestFocus() }.isSuccess
                                            }
                                            else -> false
                                        }
                                    }
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) { onOpenOverviewReader() }
                            } else {
                                Modifier
                            },
                        )
                        .padding(horizontal = if (overviewTruncated && ovFocused) 10.dp else 0.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = overview,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            lineHeight = 20.sp,
                            shadow = if (overviewTruncated && ovFocused) null else DetailsReadableTextShadow,
                        ),
                        color = if (overviewTruncated && ovFocused) Color.White else ArkTextPrimary.copy(alpha = 0.90f),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { result -> overviewTruncated = result.hasVisualOverflow },
                    )
                    if (overviewTruncated) {
                        Text(
                            text = "展开全文 ›",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 12.sp,
                                shadow = if (ovFocused) null else DetailsReadableTextShadow,
                            ),
                            color = if (ovFocused) CineArkGoldLight else CineArkTextBody,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }

            // 活规格栏（简介下方、主操作栏上方：从播放按钮按一次 ↑ 直接落到首个可切换芯片）
            if (hasLiveSpecBar) {
                Spacer(Modifier.height(12.dp))
                val specUpDownHandler = Modifier.onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (ev.key) {
                        Key.DirectionUp -> if (overview != null && overviewTruncated) {
                            runCatching { overviewBoxFocus.requester.requestFocus() }.isSuccess
                        } else false
                        Key.DirectionDown -> runCatching { playFocus.requester.requestFocus() }.isSuccess
                        else -> false
                    }
                }
                if (hasAnySwitchableChip) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (showVersionChip && liveVersionSpec != null) {
                            DetailsLiveVersionChip(
                                spec = liveVersionSpec,
                                onClick = onOpenVersionPanel,
                                modifier = Modifier
                                    .trackedFocusRequester(versionCapsuleFocus)
                                    .then(specUpDownHandler),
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

                        if (hasMultiAudio && activeAudio != null) {
                            DetailsLiveAudioChip(
                                text = formatAudioTrackCapsuleLabel(activeAudio),
                                onClick = onOpenAudioPanel,
                                modifier = Modifier
                                    .trackedFocusRequester(audioCapsuleFocus)
                                    .then(specUpDownHandler),
                            )
                        } else if (!splitSpecs.audioBadge.isNullOrBlank()) {
                            DetailsGlassBadge(text = splitSpecs.audioBadge, height = 28.dp)
                        }

                        DetailsMediaInfoIconChip(
                            onClick = onOpenMediaInfo,
                            modifier = Modifier
                                .trackedFocusRequester(specRowFocus)
                                .then(specUpDownHandler),
                        )
                    }
                } else {
                    // 单片源 + 单音轨退化态：整行合并为单一可聚焦条，点击直接打开原媒体详情页
                    var specFocused by remember { mutableStateOf(false) }
                    Row(
                        modifier = Modifier
                            .clip(DetailsCardShape10)
                            .background(if (specFocused) ArkFocusBg else Color.Transparent)
                            .border(
                                width = if (specFocused) 2.dp else 0.dp,
                                color = if (specFocused) CineArkGoldLight else Color.Transparent,
                                shape = DetailsCardShape10,
                            )
                            .trackedFocusRequester(specRowFocus)
                            .onFocusChanged { f -> specFocused = f.isFocused || f.hasFocus }
                            .then(specUpDownHandler)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { onOpenMediaInfo() }
                            .padding(horizontal = if (specFocused) 8.dp else 2.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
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
                            modifier = Modifier.graphicsLayer { alpha = if (specFocused) 1f else 0.78f },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            DetailsSpecDetailIcon(
                                tint = if (specFocused) CineArkGoldLight else ArkTextSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                            DetailsSpecChevronIcon(
                                tint = if (specFocused) CineArkGoldLight else ArkTextSecondary,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            } else {
                Spacer(Modifier.height(16.dp))
            }

            // 高反差操作栏（矢量播放图标 + 续播时露出「从头播放」圆钮）
            val playLabel = resolveDetailsPlayButtonLabel(
                item = item,
                currentWatchingEpisode = currentWatchingEpisode,
                detailsPreviewEpisode = detailsPreviewEpisode,
            )
            val hasResumeProgress = hasDetailsResumeProgress(
                item = item,
                currentWatchingEpisode = currentWatchingEpisode,
                detailsPreviewEpisode = detailsPreviewEpisode,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (ev.key) {
                        Key.DirectionUp -> {
                            if (shouldBlockHeroUpToSpec()) {
                                true
                            } else {
                                val upTarget = firstLiveSpecFocusTarget
                                    ?: overviewBoxFocus.requester.takeIf { overview != null && overviewTruncated }
                                if (upTarget != null) {
                                    runCatching { upTarget.requestFocus() }.isSuccess
                                } else false
                            }
                        }
                        Key.DirectionDown -> {
                            onPrepareLeaveHeroDown()
                            if (hasEpisodes) {
                                onJumpDownToEpisodes()
                                true
                            } else {
                                false
                            }
                        }
                        else -> false
                    }
                },
            ) {
                DetailsPrimaryPill(
                    text = playLabel,
                    onClick = { onPlay(activeVersion, if (hasExplicitAudioSelection) activeAudio else null) },
                    enabled = item != null,
                    onFocusChanged = onPlayButtonFocusChanged,
                    modifier = Modifier.trackedFocusRequester(playFocus),
                )
                if (hasResumeProgress) {
                    DetailsIconButton(
                        icon = Icons.Rounded.Replay,
                        contentDescription = "从头播放",
                        focusTooltip = "从头播放",
                        onClick = { onPlayFromStart(activeVersion, if (hasExplicitAudioSelection) activeAudio else null) },
                    )
                }
                DetailsIconButton(
                    icon = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = if (isFavorite) "取消收藏" else "收藏",
                    activeTint = if (isFavorite) CineArkError else null,
                    focusTooltip = if (isFavorite) "取消收藏" else "收藏",
                    onClick = onToggleFavorite,
                )
                DetailsIconButton(
                    icon = if (isPlayed) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                    contentDescription = if (isPlayed) "标为未看" else "标为已看",
                    activeTint = if (isPlayed) CineArkSuccess else null,
                    focusTooltip = if (isPlayed) "标为未看" else "标为已看",
                    onClick = onTogglePlayed,
                )
                DetailsIconButton(
                    icon = Icons.AutoMirrored.Filled.ManageSearch,
                    contentDescription = "其它片源",
                    activeTint = if (showCrossServerPanel) DetailsAccentGold else null,
                    focusTooltip = "其它片源",
                    modifier = Modifier.trackedFocusRequester(crossServerButtonFocus),
                    onClick = onOpenCrossServer,
                )
            }
        }

        // 右下角极简主创呼应（移除硬边矩形遮罩，依赖底层平滑渐隐与文字阴影消除剧集分季栏上方横向接缝）
        val creditLines = remember(item, md) { buildHeroCreditsLines(item = item, md = md) }
        if (creditLines.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .fillMaxWidth(0.36f)
                    .padding(start = 24.dp, end = sideMargin, top = 12.dp, bottom = creditsBottomPadding),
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
