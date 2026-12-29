package app.cineark.tv.feature.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.adaptive.ArkAdaptiveSheet
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkMediaCard
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.arkHorizontalRowBoundaryTrap
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.state.PersonalCard
import app.cineark.tv.feature.state.PersonalFeed
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield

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
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    errorMessage: String? = null,
    retrying: Boolean = false,
    retryFocusRequester: FocusRequester? = null,
    onRetry: (() -> Unit)? = null,
    showMobileViewAll: Boolean = false,
    onViewAll: (() -> Unit)? = null,
) {
    val margin = LocalArkDimens.current.pageMarginHorizontal
    Column(modifier = modifier.fillMaxWidth()) {
        if (showDivider) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = margin)
                    .padding(top = 6.dp, bottom = 10.dp)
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
                    bottom = if (isError) (if (isCompactChrome) 10.dp else 12.dp) else 4.dp,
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
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val bg = if (focused) ArkFocusBg else CineArkGlassFill
    val fg = if (focused) ArkFocusText else ArkTextPrimary
    Row(
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .arkHorizontalRowBoundaryTrap(isFirst = true, isLast = true)
            .graphicsLayer { alpha = if (retrying) 0.72f else 1f }
            .clip(PersonalRetryPillShape)
            .background(bg, PersonalRetryPillShape)
            .border(
                width = 1.dp,
                color = if (focused) CineArkGoldLight else CineArkGlassBorder,
                shape = PersonalRetryPillShape,
            )
            .arkInteractive(enabled = true, onClick = { if (!retrying) onClick() })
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
    val autoFocusFirst = true
    val serverName = card.serverLabel.trim().ifBlank { card.server.name.ifBlank { card.server.baseUrl } }
    val canDirectPlay = card.item.type != ItemType.SERIES && card.item.type != ItemType.SEASON
    val hasResumeProgress = (card.item.playbackPositionTicks ?: 0L) > 0L
    val canRemove = feed != PersonalFeed.RESUME || hasResumeProgress
    val primaryLabel = when {
        feed != PersonalFeed.RESUME -> "立即观看"
        hasResumeProgress -> "继续播放"
        else -> "播放下一集"
    }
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
        if (canRemove) {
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
