package app.cineark.tv.core.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import java.util.Locale

/** CineArk 栏目标题组件（移动端精简版）。 */
@Composable
fun ArkSectionTitle(
    title: String,
    rowFocused: Boolean,
    modifier: Modifier = Modifier,
    sourceLabel: String? = null,
) {
    val profile = LocalArkUiProfile.current
    val isCompact = profile.isCompact
    val titleScaleState = animateFloatAsState(
        targetValue = if (rowFocused) 1f else 0.96f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "arkSectionTitleScale",
    )
    val titleAlphaState = animateFloatAsState(
        targetValue = if (rowFocused) 1f else 0.84f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "arkSectionTitleAlpha",
    )
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (isCompact) 8.dp else 10.dp),
    ) {
        Box(
            modifier = Modifier
                .width(if (isCompact) 3.dp else 3.5.dp)
                .height(if (isCompact) 15.dp else 18.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(CineArkGoldLight, CineArkPrimary, CineArkAccent),
                    ),
                ),
        )
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.graphicsLayer {
                scaleX = titleScaleState.value
                scaleY = titleScaleState.value
                transformOrigin = TransformOrigin(0f, 0.85f)
                alpha = titleAlphaState.value
            },
        ) {
            Text(
                text = title,
                style = if (isCompact) {
                    MaterialTheme.typography.titleLarge.copy(fontSize = 16.5.sp, lineHeight = 22.sp)
                } else {
                    MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, lineHeight = 25.sp)
                },
                fontWeight = FontWeight.SemiBold,
                color = ArkTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (!sourceLabel.isNullOrBlank()) {
                Text(
                    text = sourceLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.Normal,
                    ),
                    color = ArkTextSecondary.copy(alpha = 0.80f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 1.dp),
                )
            }
        }
    }
}

private val ArkWatchPillShape = RoundedCornerShape(7.dp)
private val ArkWatchPillBrush = Brush.horizontalGradient(listOf(CineArkGoldLight, CineArkPrimary))
private val ArkRatingBadgeShape = RoundedCornerShape(6.dp)

/** 卡片右上角观看状态角标（已看 ✓ / 琥珀金未看集数胶囊）。 */
@Composable
fun ArkCardWatchBadge(
    played: Boolean,
    unplayedCount: Int?,
    modifier: Modifier = Modifier,
) {
    val count = unplayedCount?.takeIf { it > 0 }
    if (!played && count == null) return
    if (played) {
        Box(
            modifier = modifier
                .padding(7.dp)
                .size(22.dp)
                .background(CineArkBg.copy(alpha = 0.84f), CircleShape)
                .border(1.dp, CineArkPrimary.copy(alpha = 0.78f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = "已完成",
                tint = CineArkGoldLight,
                modifier = Modifier.size(13.dp),
            )
        }
    } else if (count != null) {
        Box(
            modifier = modifier
                .padding(6.dp)
                .defaultMinSize(minWidth = 22.dp, minHeight = 20.dp)
                .background(ArkWatchPillBrush, ArkWatchPillShape)
                .border(0.8.dp, CineArkGoldLight.copy(alpha = 0.75f), ArkWatchPillShape)
                .padding(horizontal = 6.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
                color = ArkTextOnGold,
                maxLines = 1,
            )
        }
    }
}

/** 卡片右下角社区评分徽标：磨砂曜石底 + 琥珀金细边 + 暖金星标。 */
@Composable
fun ArkCardRatingText(
    rating: Double?,
    modifier: Modifier = Modifier,
) {
    val score = rating?.takeIf { it > 0.0 } ?: return
    Row(
        modifier = modifier
            .padding(end = 7.dp, bottom = 7.dp)
            .background(CineArkBg.copy(alpha = 0.82f), ArkRatingBadgeShape)
            .border(0.8.dp, CineArkPrimary.copy(alpha = 0.38f), ArkRatingBadgeShape)
            .padding(horizontal = 6.dp, vertical = 2.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
    ) {
        Text(
            text = "★",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = CineArkGoldLight,
            maxLines = 1,
        )
        Text(
            text = String.format(Locale.ROOT, "%.1f", score),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.5.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum",
            ),
            color = ArkTextPrimary,
            maxLines = 1,
        )
    }
}

/** 移动端卡片下方文字槽。 */
@Composable
fun ArkCardCaption(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    rowFocused: Boolean,
    cardFocused: Boolean,
    twoLines: Boolean = true,
    alwaysShow: Boolean = false,
    subtitleMaxLines: Int = 1,
) {
    val isCompactMobile = LocalArkUiProfile.current.isCompact
    val captionAlpha = if (rowFocused) 1f else if (alwaysShow) 0.90f else 0.88f
    val minHeight = if (isCompactMobile) {
        if (twoLines) {
            if (subtitleMaxLines > 1) 58.dp else 44.dp
        } else 28.dp
    } else {
        if (twoLines) {
            if (subtitleMaxLines > 1) 74.dp else 62.dp
        } else 40.dp
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .graphicsLayer { alpha = captionAlpha }
            .padding(top = if (isCompactMobile) 6.dp else 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (cardFocused) FontWeight.SemiBold else FontWeight.Normal,
            color = ArkTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = if (cardFocused) 1f else 0.94f },
        )
        if (twoLines && !subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 15.sp),
                color = if (cardFocused) CineArkGoldLight.copy(alpha = 0.88f) else ArkTextSecondary.copy(alpha = 0.72f),
                maxLines = subtitleMaxLines,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
            )
        }
    }
}
