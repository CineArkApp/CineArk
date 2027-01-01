package app.cineark.tv.feature.details

import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Replay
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkScrimHeavy
import app.cineark.tv.core.ui.theme.CineArkScrimSolid
import app.cineark.tv.core.ui.theme.CineArkTextBody
import app.cineark.tv.core.ui.theme.CinemaSelectionRowIdleBg
import app.cineark.tv.core.ui.theme.CinemaSelectionRowSelectedBg
import app.cineark.tv.core.ui.theme.optimizeCardImageUrl
import coil3.compose.AsyncImage
import kotlinx.coroutines.yield

/** 全屏完整剧情简介阅读浮层。 */
@Composable
internal fun OverviewReaderOverlay(
    title: String,
    overview: String,
    posterUrl: String?,
    onDismiss: () -> Unit = {},
) {
    val profile = LocalArkUiProfile.current
    val isCompactMobile = profile.isMobileLayout
    if (isCompactMobile) {
        val compactTopSafe = rememberCompactTopSafePadding(extra = 8.dp)
        Column(
            Modifier
                .fillMaxSize()
                .zIndex(60f)
                .background(CineArkScrimSolid.copy(alpha = 0.98f))
                .pointerInput(Unit) { detectTapGestures {} }
                .horizontalDisplayCutoutPadding()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = compactTopSafe, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ArkCompactBackButton(onClick = onDismiss)
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = ArkTextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 6.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                if (overview.isNotBlank()) {
                    Text(
                        text = overview,
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp),
                        color = CineArkTextBody,
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
        }
        return
    }
    Box(
        Modifier
            .fillMaxSize()
            .zIndex(60f)
            .background(CineArkScrimSolid.copy(alpha = 0.98f))
            .pointerInput(Unit) { detectTapGestures {} }
            .horizontalDisplayCutoutPadding()
            .navigationBarsPadding()
            .padding(horizontal = 56.dp, vertical = 48.dp),
    ) {
        Row(
            Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(52.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    ArkCompactBackButton(onClick = onDismiss)
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                        color = ArkTextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (overview.isNotBlank()) {
                    Text(
                        text = overview,
                        style = MaterialTheme.typography.titleMedium.copy(lineHeight = 30.sp),
                        color = CineArkTextBody,
                    )
                }
                Spacer(Modifier.height(16.dp))
            }
            if (!posterUrl.isNullOrBlank()) {
                val optimizedPoster = remember(posterUrl) { optimizeCardImageUrl(posterUrl, 400) }
                AsyncImage(
                    model = optimizedPoster,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(172.dp)
                        .aspectRatio(2f / 3f)
                        .clip(DetailsPosterShape14),
                )
            }
        }
    }
}

@Composable
internal fun VersionPanelRow(
    primary: String,
    secondary: String,
    selected: Boolean = false,
    focusRequester: FocusRequester? = null,
    primaryContent: (@Composable (focused: Boolean) -> Unit)? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val rowShape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .zIndex(if (focused) 1f else 0f)
            .clip(rowShape)
            .then(
                when {
                    focused -> Modifier.background(DetailsSidePanelFocusBrush, rowShape)
                    selected -> Modifier.background(CinemaSelectionRowSelectedBg, rowShape)
                    else -> Modifier.background(CinemaSelectionRowIdleBg, rowShape)
                },
            )
            .border(
                width = if (focused) 1.5.dp else 0.8.dp,
                color = when {
                    focused -> DetailsSidePanelFocusBorder
                    selected -> DetailsAccentGold.copy(alpha = 0.48f)
                    else -> Color.White.copy(alpha = 0.08f)
                },
                shape = rowShape,
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (primaryContent != null) {
                primaryContent(focused)
            } else {
                Text(
                    text = primary,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (focused) Color.White else ArkTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (secondary.isNotBlank()) {
                Text(
                    text = secondary,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (focused) DetailsSidePanelFocusSubText.copy(alpha = 0.85f) else ArkTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "已选中",
                tint = if (focused) CineArkGoldLight else DetailsAccentGold,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
