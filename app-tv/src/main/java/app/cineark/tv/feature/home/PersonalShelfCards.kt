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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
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
import app.cineark.tv.core.ui.theme.CineArkErrorSoft
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassDivider
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CinemaDangerFocusBg
import app.cineark.tv.core.ui.theme.CinemaDangerFocusBorder
import app.cineark.tv.core.ui.theme.CinemaGlassDangerBorder
import app.cineark.tv.core.ui.theme.CinemaGlassDangerBrush
import app.cineark.tv.core.ui.theme.CineArkSurfaceElevated
import app.cineark.tv.core.ui.theme.CineArkSurfaceWarm
import app.cineark.tv.core.ui.theme.arkHorizontalRowBoundaryTrap
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.state.PersonalCard
import app.cineark.tv.feature.state.PersonalFeed
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield

internal val PersonalWarmGlassIdleBrush = Brush.linearGradient(
    listOf(
        CineArkSurfaceWarm.copy(alpha = 0.84f),
        CineArkSurfaceElevated.copy(alpha = 0.80f),
    ),
)
internal val PersonalWarmGlassFocusBrush = Brush.linearGradient(
    listOf(
        CineArkGlassFillWarm,
        CineArkSurfaceWarm,
    ),
)
internal val PersonalRetryPillShape = RoundedCornerShape(percent = 50)

internal fun personalServerDisplayName(server: MediaServer, cards: List<PersonalCard> = emptyList()): String =
    cards.firstOrNull()?.serverLabel?.trim()?.takeIf { it.isNotEmpty() }
        ?: server.name.trim().ifBlank { server.type.name }

internal fun personalSectionErrorText(errorMessage: String?): String {
    val clean = errorMessage?.trim().orEmpty()
    if (clean.isEmpty() || clean.length > 16) return "连接超时"
    return if (clean.any { it in '\u4e00'..'\u9fff' }) clean else "连接超时"
}

internal fun formatHistoryResumeSubtitle(item: LibraryItem): String? {
    val ep = item.cardSubtitleText()
    val run = item.runTicks ?: 0L
    val pos = item.playbackPositionTicks ?: 0L
    val remaining = if (run > 0L && pos in 1L until run) {
        val remainSec = ((run - pos) / 10_000_000L).coerceAtLeast(1L)
        val remainMin = ((remainSec + 30L) / 60L).coerceAtLeast(1L)
        if (remainMin >= 60L) {
            val h = remainMin / 60L
            val m = remainMin % 60L
            if (m > 0L) "剩余 ${h}小时${m}分" else "剩余 ${h}小时"
        } else {
            "剩余 ${remainMin}分钟"
        }
    } else if (run > 0L && pos > 0L) {
        val pct = ((pos.toDouble() / run.toDouble()) * 100.0).toInt().coerceIn(1, 99)
        "已看 $pct%"
    } else if (!item.userDataPlayed && pos <= 0L && item.type == ItemType.EPISODE) {
        "接下来观看"
    } else {
        null
    }
    return listOfNotNull(ep, remaining).joinToString(" · ").ifBlank { null }
}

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
                    .background(CineArkGlassDivider),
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
                width = if (focused) 2.dp else 1.dp,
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
            tint = CineArkGoldLight,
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
    isLandscape: Boolean = false,
    focusScale: Float? = null,
    cardFocusRequester: FocusRequester? = null,
    secondaryFocusRequester: FocusRequester? = null,
    focusModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val item = card.item
    val anchorRegistry = LocalCardMenuAnchorRegistry.current
    var cardCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val effectiveFocusScale = if (profile.useFocusZoom) (focusScale ?: dimens.defaultCardScale) else 1f
    val keepHighlighted = anchorRegistry?.activeMenuKey == card.key
    ArkMediaCard(
        title = item.cardTitleText(),
        subtitle = item.cardSubtitleText(),
        imageUrl = if (isLandscape) (item.backdropUrl ?: item.imageTag) else (item.imageTag ?: item.backdropUrl),
        aspectRatio = if (isLandscape) 16f / 9f else 2f / 3f,
        cardWidth = cardWidth,
        placeholderText = item.name.take(1),
        optimizeMaxWidth = if (isLandscape) ArkCardMetrics.LandscapeImageMaxWidth else ArkCardMetrics.PortraitImageMaxWidth,
        played = item.userDataPlayed,
        unplayedCount = item.unplayedItemCount,
        rating = item.communityRating,
        showWatchIndicators = cardAppearance.showWatchIndicators,
        showRatings = cardAppearance.showRatings,
        showBottomVignette = true,
        rowFocused = rowFocused,
        cardGlowEnabled = cardAppearance.cardGlowEnabled,
        cardBorderBreathingEnabled = cardAppearance.cardBorderBreathingEnabled,
        focusScale = focusScale,
        keepHighlighted = keepHighlighted,
        cardFocusRequester = cardFocusRequester,
        secondaryFocusRequester = secondaryFocusRequester,
        focusModifier = focusModifier,
        onClick = onClick,
        onLongClick = {
            anchorRegistry?.captureAnchor(
                coords = cardCoords,
                scale = effectiveFocusScale,
                menuKey = card.key,
            )
            onMoreClick()
        },
        onLongClickLabel = "收藏选项",
        onFocused = onCardFocused,
        onImageCoordinates = { coords -> cardCoords = coords },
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
 * 历史/收藏卡片长按就地弹出的精简锚定式上下文菜单（无标题栏、无与单击重复项）：
 * - 观看记录：移除（有进度时） / 收藏（单集自动收藏整部剧集） / 标为已看
 * - 收藏：标为已看 / 取消收藏
 */
@Composable
internal fun PersonalCardActionSheet(
    card: PersonalCard?,
    feed: PersonalFeed,
    isFavorite: Boolean,
    onDismiss: () -> Unit,
    onToggleFavorite: (PersonalCard) -> Unit,
    onTogglePlayed: (PersonalCard) -> Unit,
    onRemove: (PersonalCard) -> Unit,
    anchorRect: Rect? = null,
) {
    if (card == null) return
    val hasResumeProgress = (card.item.playbackPositionTicks ?: 0L) > 0L
    val isPlayed = card.item.userDataPlayed
    val seriesTarget = app.cineark.tv.feature.server.resolveSeriesPlayedTarget(card.item)

    val actions = buildList {
        if (feed == PersonalFeed.RESUME) {
            add(
                AnchoredCardMenuAction(
                    label = if (isFavorite) "取消收藏" else "收藏",
                    icon = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    onClick = { onToggleFavorite(card) },
                ),
            )
            add(
                AnchoredCardMenuAction(
                    label = if (isPlayed) "标为未看" else "标为已看",
                    icon = Icons.Filled.CheckCircle,
                    onClick = { onTogglePlayed(card) },
                ),
            )
            if (seriesTarget != null) {
                add(
                    AnchoredCardMenuAction(
                        label = "整部剧标为已看",
                        icon = Icons.Filled.DoneAll,
                        onClick = { onTogglePlayed(PersonalCard(card.server, seriesTarget)) },
                    ),
                )
            }
            if (hasResumeProgress) {
                add(
                    AnchoredCardMenuAction(
                        label = "移出继续观看",
                        icon = Icons.Filled.DeleteOutline,
                        destructive = true,
                        onClick = { onRemove(card) },
                    ),
                )
            }
        } else {
            add(
                AnchoredCardMenuAction(
                    label = if (isPlayed) "标为未看" else "标为已看",
                    icon = Icons.Filled.CheckCircle,
                    onClick = { onTogglePlayed(card) },
                ),
            )
            add(
                AnchoredCardMenuAction(
                    label = "取消收藏",
                    icon = Icons.Filled.FavoriteBorder,
                    destructive = true,
                    onClick = { onRemove(card) },
                ),
            )
        }
    }

    AnchoredCardContextMenu(
        anchorRect = anchorRect,
        actions = actions,
        onDismiss = onDismiss,
        focusKey = card.key,
    )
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
        focused && destructive -> Color.White
        destructive -> CineArkError
        else -> CineArkGoldLight
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(ResumeActionShape)
            .then(
                when {
                    focused && destructive -> Modifier
                        .background(CinemaDangerFocusBg, ResumeActionShape)
                        .border(2.dp, CinemaDangerFocusBorder, ResumeActionShape)
                    focused -> Modifier
                        .background(ArkFocusBg, ResumeActionShape)
                        .border(2.dp, CineArkGoldLight, ResumeActionShape)
                    destructive -> Modifier
                        .background(CinemaGlassDangerBrush, ResumeActionShape)
                        .border(1.dp, CinemaGlassDangerBorder, ResumeActionShape)
                    else -> Modifier.background(CineArkGlassHighlight, ResumeActionShape)
                },
            )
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
            color = when {
                focused && destructive -> Color.White
                focused -> ArkFocusText
                destructive -> CineArkErrorSoft
                else -> ArkTextPrimary
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
