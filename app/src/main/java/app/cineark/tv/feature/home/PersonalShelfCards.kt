package app.cineark.tv.feature.home

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.adaptive.ArkAdaptiveSheet
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkCardHighlight
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkCardShape
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkMediaCard
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkCardBottomVignette
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.feature.server.ItemType
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield
import app.cineark.tv.core.ui.theme.CineArkGoldBrush
import app.cineark.tv.core.ui.theme.CineArkBeamBrush
import app.cineark.tv.core.ui.theme.DashboardLibraryTileBrush
import app.cineark.tv.core.ui.theme.ResumePillShape
import app.cineark.tv.feature.state.PersonalFeed
import app.cineark.tv.feature.state.PersonalCard

/**
 * 纯文本服务器标题行（供历史与收藏多服分组共用）：
 * - 在线服：仅纯文本服务器名（零头像/Emoji、零「当前」徽标、零数量、零彩点）
 * - 超时服：服务器名旁低饱和「连接超时」+ 右侧磨砂「重试」按钮
 * - 手机端溢出时右侧可选静默「全部 ›」
 */
@Composable
internal fun PersonalServerHeaderRow(
    serverName: String,
    showDivider: Boolean,
    isCompactChrome: Boolean,
    isError: Boolean = false,
    errorMessage: String? = null,
    retrying: Boolean = false,
    retryFocusRequester: FocusRequester? = null,
    onRetry: (() -> Unit)? = null,
    showMobileViewAll: Boolean = false,
    onViewAll: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val margin = LocalArkDimens.current.pageMarginHorizontal
    Column(modifier = modifier.fillMaxWidth()) {
        if (showDivider) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = margin)
                    .padding(top = if (isCompactChrome) 6.dp else 10.dp, bottom = if (isCompactChrome) 10.dp else 14.dp)
                    .height(0.8.dp)
                    .background(CineArkGlassBorder.copy(alpha = 0.42f)),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = margin,
                    end = margin,
                    top = if (!showDivider) (if (isCompactChrome) 4.dp else 6.dp) else 0.dp,
                    bottom = if (isError) (if (isCompactChrome) 10.dp else 14.dp) else (if (isCompactChrome) 4.dp else 6.dp),
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = serverName,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = if (isCompactChrome) 17.sp else 20.sp,
                        lineHeight = if (isCompactChrome) 22.sp else 26.sp,
                    ),
                    fontWeight = FontWeight.SemiBold,
                    color = ArkTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isError) {
                    Text(
                        text = personalSectionErrorText(errorMessage),
                        style = MaterialTheme.typography.bodySmall,
                        color = ArkTextSecondary.copy(alpha = 0.78f),
                        maxLines = 1,
                    )
                }
            }
            if (isError && onRetry != null) {
                Spacer(Modifier.width(12.dp))
                PersonalFrostedRetryButton(
                    retrying = retrying,
                    focusRequester = retryFocusRequester,
                    onClick = onRetry,
                )
            } else if (showMobileViewAll && onViewAll != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "全部 ›",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = CineArkGoldLight.copy(alpha = 0.90f),
                    modifier = Modifier
                        .clip(PersonalRetryPillShape)
                        .arkInteractive(onClick = onViewAll)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
internal fun PersonalFrostedRetryButton(
    retrying: Boolean,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> ArkFocusBg
        else -> CineArkGlassFill
    }
    val fg = if (focused) ArkFocusText else ArkTextPrimary
    Row(
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(PersonalRetryPillShape)
            .background(bg, PersonalRetryPillShape)
            .border(
                width = 1.dp,
                color = if (focused) CineArkGoldLight else CineArkGlassBorder,
                shape = PersonalRetryPillShape,
            )
            .arkInteractive(enabled = !retrying, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Refresh,
            contentDescription = "重试",
            tint = if (focused) ArkFocusText else CineArkGoldLight,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = if (retrying) "重试中…" else "重试",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = fg,
            maxLines = 1,
        )
    }
}

/**
 * 16:9 历史/续播卡片（零左上角服务器角标，纯剧照 + 琥珀进度条 + 标题 + 集数/剩余时间；
 * 手机端右上角提供轻磨砂 ⋮ 按钮，TV/手机均支持长按弹起操作面板）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PersonalResumeCard(
    card: PersonalCard,
    cardWidth: Dp?,
    rowFocused: Boolean,
    cardAppearance: DashboardCardAppearance,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    onCardFocused: (String?) -> Unit = {},
    cardFocusRequester: FocusRequester? = null,
    secondaryFocusRequester: FocusRequester? = null,
    focusModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val item = card.item
    val run = item.runTicks ?: 0L
    val pos = item.playbackPositionTicks ?: 0L
    val progress = if (run > 0L) (pos.toFloat() / run.toFloat()).coerceIn(0f, 1f) else 0f
    val mainTitle = item.cardTitleText()
    val subtitle = remember(item) { formatHistoryResumeSubtitle(item) }

    ArkMediaCard(
        title = mainTitle,
        subtitle = subtitle,
        alwaysShowCaption = true,
        imageUrl = item.backdropUrl ?: item.imageTag,
        aspectRatio = 16f / 9f,
        cardWidth = cardWidth,
        placeholderText = mainTitle.take(1),
        optimizeMaxWidth = ArkCardMetrics.LandscapeImageMaxWidth,
        played = false,
        unplayedCount = null,
        rating = item.communityRating,
        showWatchIndicators = false,
        showRatings = cardAppearance.showRatings,
        showBottomVignette = true,
        strongVignette = true,
        ratingBottomPadding = if (progress > 0f) 10.dp else 0.dp,
        rowFocused = rowFocused,
        cardGlowEnabled = cardAppearance.cardGlowEnabled,
        cardBorderBreathingEnabled = cardAppearance.cardBorderBreathingEnabled,
        cardFocusRequester = cardFocusRequester,
        secondaryFocusRequester = secondaryFocusRequester,
        focusModifier = focusModifier,
        onClick = onClick,
        onLongClick = onMoreClick,
        onLongClickLabel = "继续观看选项",
        onFocused = onCardFocused,
        modifier = modifier,
    ) { focused ->
        if (!profile.isTv) {
            PersonalCardMoreButton(
                onClick = onMoreClick,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp),
            )
        }
        val pillAlphaState = animateFloatAsState(
            targetValue = if (focused && profile.useFocusZoom) 1f else 0f,
            animationSpec = tween(durationMillis = 100, easing = FastOutSlowInEasing),
            label = "historyResumePillAlpha",
        )
        if (progress > 0f) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .height(3.5.dp)
                    .clip(ResumePillShape)
                    .background(CineArkOnDark.copy(alpha = 0.24f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(progress)
                        .height(3.5.dp)
                        .clip(ResumePillShape)
                        .background(CineArkBeamBrush),
                )
            }
        }
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = 8.dp, bottom = 14.dp)
                .graphicsLayer { alpha = pillAlphaState.value }
                .background(CineArkBg.copy(alpha = 0.86f), ResumePillShape)
                .border(1.dp, CineArkPrimary.copy(alpha = 0.72f), ResumePillShape)
                .padding(start = 6.dp, end = 9.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = CineArkGoldLight,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = "继续播放",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = ArkTextPrimary,
            )
        }
    }
}

/**
 * 2:3 收藏海报卡（零左上角服务器角标；手机端左下提供轻磨砂 ⋮ 按钮，避开右上观看角标与右下评分）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PersonalFavoritePosterCard(
    card: PersonalCard,
    cardWidth: Dp?,
    rowFocused: Boolean,
    cardAppearance: DashboardCardAppearance,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    onCardFocused: (String?) -> Unit = {},
    cardFocusRequester: FocusRequester? = null,
    secondaryFocusRequester: FocusRequester? = null,
    focusModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val item = card.item
    ArkMediaCard(
        title = item.cardTitleText(),
        subtitle = item.cardSubtitleText(),
        imageUrl = item.imageTag ?: item.backdropUrl,
        aspectRatio = 2f / 3f,
        cardWidth = cardWidth,
        placeholderText = item.name.take(1),
        optimizeMaxWidth = ArkCardMetrics.PortraitImageMaxWidth,
        played = item.userDataPlayed,
        unplayedCount = item.unplayedItemCount,
        rating = item.communityRating,
        showWatchIndicators = cardAppearance.showWatchIndicators,
        showRatings = cardAppearance.showRatings,
        showBottomVignette = true,
        rowFocused = rowFocused,
        cardGlowEnabled = cardAppearance.cardGlowEnabled,
        cardBorderBreathingEnabled = cardAppearance.cardBorderBreathingEnabled,
        cardFocusRequester = cardFocusRequester,
        secondaryFocusRequester = secondaryFocusRequester,
        focusModifier = focusModifier,
        onClick = onClick,
        onLongClick = onMoreClick,
        onLongClickLabel = "收藏选项",
        onFocused = onCardFocused,
        modifier = modifier,
    ) {
        if (!profile.isTv) {
            PersonalCardMoreButton(
                onClick = onMoreClick,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp),
            )
        }
    }
}

@Composable
internal fun PersonalCardMoreButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(CineArkBg.copy(alpha = 0.72f), CircleShape)
            .border(0.8.dp, CineArkGlassBorder, CircleShape)
            .arkInteractive(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.MoreVert,
            contentDescription = "更多操作",
            tint = ArkTextPrimary,
            modifier = Modifier.size(16.dp),
        )
    }
}

/** 手机端单服「继续观看」简洁竖向列表项（16:9 封面+琥珀进度条 + 标题/集数与剩余时间 + 右侧 ⋮）。 */
@Composable
internal fun MobileHistoryListCard(
    card: PersonalCard,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val item = card.item
    val run = item.runTicks ?: 0L
    val pos = item.playbackPositionTicks ?: 0L
    val progress = if (run > 0L) (pos.toFloat() / run.toFloat()).coerceIn(0f, 1f) else 0f
    val imageUrl = remember(item.backdropUrl, item.imageTag) {
        optimizeCardImageUrl(item.backdropUrl ?: item.imageTag, ArkCardMetrics.LandscapeImageMaxWidth)
    }
    val title = item.cardTitleText()
    val subtitle = remember(item) { formatHistoryResumeSubtitle(item) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(PersonalMobileRowCardShape)
            .background(CineArkGlassFill, PersonalMobileRowCardShape)
            .border(0.8.dp, CineArkGlassBorder, PersonalMobileRowCardShape)
            .arkInteractive(onClick = onClick, onLongClick = onMoreClick, onLongClickLabel = "继续观看选项")
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .width(132.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(DashboardLibraryTileBrush),
            contentAlignment = Alignment.Center,
        ) {
            if (!imageUrl.isNullOrBlank()) {
                AsyncImage(
                    model = imageUrl,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    onSuccess = { success ->
                        ImagePaletteExtractor.cacheFromCoilImageAsync(imageUrl, success.result.image)
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = title.take(1),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = ArkTextSecondary,
                )
            }
            CineArkCardBottomVignette(modifier = Modifier.align(Alignment.BottomCenter), strong = true)
            if (progress > 0f) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 5.dp)
                        .height(3.dp)
                        .clip(ResumePillShape)
                        .background(CineArkOnDark.copy(alpha = 0.24f)),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(progress)
                            .height(3.dp)
                            .clip(ResumePillShape)
                            .background(CineArkBeamBrush),
                    )
                }
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = ArkTextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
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
        PersonalCardMoreButton(onClick = onMoreClick)
    }
}

/** 行末暖玻璃「全部」卡（匹配 16:9 或 2:3 尺寸，带焦点高亮与底部等高占位，避免与同行卡错位）。 */
@Composable
internal fun PersonalViewAllCard(
    label: String,
    countLabel: String,
    isPortrait: Boolean,
    rowFocused: Boolean,
    cardGlowEnabled: Boolean,
    cardBorderBreathingEnabled: Boolean,
    onClick: () -> Unit,
    cardFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val cardWidth = if (isPortrait) dimens.portraitCardWidth else dimens.landscapeCardWidth
    val ratio = if (isPortrait) 2f / 3f else 16f / 9f
    val captionReserve = if (profile.isCompact && !profile.isTv) 44.dp else 62.dp

    Column(
        modifier = modifier
            .width(cardWidth)
            .zIndex(if (focused || hovered) 1f else 0f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(ratio)
                .then(if (cardFocusRequester != null) Modifier.focusRequester(cardFocusRequester) else Modifier)
                .onFocusChanged { focused = it.isFocused || it.hasFocus }
                .arkInteractive(
                    onClick = onClick,
                    interactionSource = interactionSource,
                )
                .arkCardHighlight(
                    focused = focused,
                    hovered = hovered,
                    pressed = pressed,
                    scale = dimens.defaultCardScale,
                    shape = ArkCardShape,
                    glowColor = CineArkPrimary,
                    enableGlow = cardGlowEnabled,
                    enableBreathing = cardBorderBreathingEnabled,
                    dimmed = rowFocused && !focused,
                )
                .background(
                    if (focused) PersonalWarmGlassFocusBrush else PersonalWarmGlassIdleBrush,
                    ArkCardShape,
                )
                .border(
                    width = 1.dp,
                    color = if (focused) CineArkGoldLight.copy(alpha = 0.65f) else CineArkGlassBorder,
                    shape = ArkCardShape,
                )
                .clip(ArkCardShape),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(if (isPortrait) 42.dp else 36.dp)
                        .clip(CircleShape)
                        .then(
                            if (focused) {
                                Modifier.background(CineArkGoldBrush, CircleShape)
                            } else {
                                Modifier
                                    .background(CineArkPrimary.copy(alpha = 0.16f), CircleShape)
                                    .border(1.dp, CineArkPrimary.copy(alpha = 0.45f), CircleShape)
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = label,
                        tint = if (focused) ArkFocusText else CineArkGoldLight,
                        modifier = Modifier.size(if (isPortrait) 20.dp else 18.dp),
                    )
                }
                Spacer(Modifier.height(if (isPortrait) 12.dp else 8.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = ArkTextPrimary,
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = countLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (focused) CineArkGoldLight else ArkTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Spacer(Modifier.height(captionReserve))
    }
}

/**
 * 历史/收藏卡片长按（TV）或点 ⋮（手机）弹出的自适应操作面板（ArkAdaptiveSheet）。
 */
@Composable
internal fun PersonalCardActionSheet(
    card: PersonalCard?,
    feed: PersonalFeed,
    onDismiss: () -> Unit,
    onPlay: (PersonalCard) -> Unit,
    onOpenDetails: (PersonalCard) -> Unit,
    onRemove: (PersonalCard) -> Unit,
) {
    if (card == null) return
    val profile = LocalArkUiProfile.current
    val autoFocusFirst = !profile.useBottomSheetForPanels && profile.isTv
    val serverName = card.serverLabel.trim().ifBlank { card.server.name.ifBlank { card.server.baseUrl } }
    val canDirectPlay = card.item.type != ItemType.SERIES && card.item.type != ItemType.SEASON
    val primaryLabel = if (feed == PersonalFeed.RESUME) "继续播放" else "立即观看"
    val removeLabel = if (feed == PersonalFeed.RESUME) {
        "移出「$serverName」继续观看"
    } else {
        "取消「$serverName」收藏"
    }
    val removeIcon = if (feed == PersonalFeed.RESUME) Icons.Filled.DeleteOutline else Icons.Filled.FavoriteBorder

    ArkAdaptiveSheet(
        visible = true,
        onDismiss = onDismiss,
        title = card.item.cardTitleText(),
    ) {
        if (canDirectPlay) {
            PersonalSheetActionRow(
                label = primaryLabel,
                icon = Icons.Rounded.PlayArrow,
                autoFocus = autoFocusFirst,
                focusKey = card.key,
                onClick = {
                    onDismiss()
                    onPlay(card)
                },
            )
        }
        PersonalSheetActionRow(
            label = "进入详情页",
            icon = Icons.AutoMirrored.Filled.OpenInNew,
            autoFocus = autoFocusFirst && !canDirectPlay,
            focusKey = card.key,
            onClick = {
                onDismiss()
                onOpenDetails(card)
            },
        )
        PersonalSheetActionRow(
            label = removeLabel,
            icon = removeIcon,
            destructive = true,
            onClick = {
                onDismiss()
                onRemove(card)
            },
        )
    }
}

@Composable
internal fun PersonalSheetActionRow(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    destructive: Boolean = false,
    autoFocus: Boolean = false,
    focusKey: Any = Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val firstFocus = remember { FocusRequester() }
    if (autoFocus) {
        LaunchedEffect(focusKey) {
            for (attempt in 0 until 8) {
                yield()
                runCatching { firstFocus.requestFocus() }
                yield()
                if (focused) break
                delay(16)
            }
        }
    }
    val tint = when {
        focused -> ArkFocusText
        destructive -> CineArkError
        else -> CineArkGoldLight
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(ResumeActionShape)
            .background(if (focused) ArkFocusBg else CineArkGlassHighlight)
            .then(if (autoFocus) Modifier.focusRequester(firstFocus) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(21.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
            color = if (focused) ArkFocusText else if (destructive) CineArkError else ArkTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

