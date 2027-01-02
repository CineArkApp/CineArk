package app.cineark.tv.feature.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkCardHighlight
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkCardShape
import app.cineark.tv.core.ui.theme.ArkMediaCard
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextOnGold
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBeamBrush
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGoldBrush
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.ResumePillShape
import app.cineark.tv.core.ui.theme.TvCinemaFocusGlassBrush
import app.cineark.tv.feature.state.PersonalCard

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
    focusScale: Float? = null,
    cardFocusRequester: FocusRequester? = null,
    secondaryFocusRequester: FocusRequester? = null,
    focusModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val item = card.item
    val run = item.runTicks ?: 0L
    val pos = item.playbackPositionTicks ?: 0L
    val progress = if (run > 0L) (pos.toFloat() / run.toFloat()).coerceIn(0f, 1f) else 0f
    val mainTitle = item.cardTitleText()
    val subtitleParts = remember(item) { resolveHistoryResumeSubtitleParts(item) }
    val subtitle = remember(subtitleParts) { subtitleParts?.toPlainText() }
    val anchorRegistry = LocalCardMenuAnchorRegistry.current
    var cardCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val effectiveFocusScale = if (profile.useFocusZoom) (focusScale ?: dimens.defaultCardScale) else 1f
    val keepHighlighted = anchorRegistry?.activeMenuKey == card.key

    ArkMediaCard(
        title = mainTitle,
        subtitle = subtitle,
        subtitleParts = subtitleParts,
        alwaysShowCaption = true,
        imageUrl = item.backdropUrl ?: item.imageTag,
        aspectRatio = 16f / 9f,
        cardWidth = cardWidth,
        placeholderText = mainTitle.take(1),
        optimizeMaxWidth = ArkCardMetrics.LandscapeImageMaxWidth,
        enablePortraitInLandscapeFallback = true,
        initialPortraitInLandscape = item.backdropUrl.isNullOrBlank(),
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
        onLongClickLabel = "继续观看选项",
        onFocused = onCardFocused,
        onImageCoordinates = { coords -> cardCoords = coords },
        modifier = modifier,
    ) { _ ->
        if (!profile.isTv) {
            PersonalCardMoreButton(
                onClick = onMoreClick,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp),
            )
        }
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
    }
}
