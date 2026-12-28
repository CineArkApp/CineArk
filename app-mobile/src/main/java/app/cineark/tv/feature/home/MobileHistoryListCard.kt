package app.cineark.tv.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBeamBrush
import app.cineark.tv.core.ui.theme.CineArkCardBottomVignette
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.DashboardLibraryTileBrush
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.ResumePillShape
import app.cineark.tv.feature.state.PersonalCard
import coil3.compose.AsyncImage

internal val PersonalMobileRowCardShape = RoundedCornerShape(12.dp)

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
