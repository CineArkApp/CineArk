package app.cineark.tv.feature.details

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkScrimSolid
import app.cineark.tv.core.ui.theme.CineArkTextBody
import app.cineark.tv.core.ui.theme.CineArkTextOnFocusMuted
import app.cineark.tv.core.ui.theme.optimizeCardImageUrl
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/** 全屏完整剧情简介阅读浮层（TV 端无屏幕返回键，支持遥控器上下键滚动并按返回键退出）。 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun OverviewReaderOverlay(
    title: String,
    overview: String,
    posterUrl: String?,
    onDismiss: () -> Unit = {},
) {
    val scrollState = rememberScrollState()
    val stepPx = with(LocalDensity.current) { 130.dp.roundToPx() }
    val scope = rememberCoroutineScope()
    val overlayFocus = remember { FocusRequester() }
    LaunchedEffect(title, overview) {
        for (attempt in 0 until 8) {
            withFrameNanos { }
            if (runCatching { overlayFocus.requestFocus() }.isSuccess) break
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .zIndex(60f)
            .background(CineArkScrimSolid.copy(alpha = 0.98f))
            .pointerInput(Unit) { detectTapGestures {} }
            .focusRequester(overlayFocus)
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup()
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.key) {
                    Key.DirectionDown -> {
                        scope.launch { scrollState.animateScrollTo((scrollState.value + stepPx).coerceAtMost(scrollState.maxValue)) }
                        true
                    }
                    Key.DirectionUp -> {
                        scope.launch { scrollState.animateScrollTo((scrollState.value - stepPx).coerceAtLeast(0)) }
                        true
                    }
                    else -> false
                }
            }
            .padding(horizontal = 112.dp, vertical = 68.dp),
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
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = ArkTextPrimary,
                )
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
internal fun EpisodeMenuRow(
    icon: ImageVector,
    label: String,
    trailingChevron: Boolean = false,
    activeTint: Boolean = false,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    val profile = LocalArkUiProfile.current
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused && profile.useFocusZoom) 1.02f else 1f,
        animationSpec = DetailsFocusScaleSpec,
        label = "episode_menu_row_scale",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(DetailsCardShape10)
            .then(
                if (focused) Modifier.background(DetailsSidePanelFocusBrush, DetailsCardShape10)
                else Modifier.background(Color.Transparent, DetailsCardShape10),
            )
            .border(
                width = if (focused) 1.5.dp else 0.dp,
                color = if (focused) DetailsSidePanelFocusBorder else Color.Transparent,
                shape = DetailsCardShape10,
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = when {
                activeTint -> CineArkGoldLight
                focused -> Color.White
                else -> ArkTextPrimary
            },
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
            color = if (focused) Color.White else ArkTextPrimary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailingChevron) {
            Text(
                text = "›",
                style = MaterialTheme.typography.titleMedium,
                color = if (focused) CineArkGoldLight else ArkTextSecondary,
            )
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
    val profile = LocalArkUiProfile.current
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused && profile.useFocusZoom) 1.02f else 1f,
        animationSpec = DetailsFocusScaleSpec,
        label = "version_panel_row_scale",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(DetailsCardShape10)
            .then(
                when {
                    focused -> Modifier.background(DetailsSidePanelFocusBrush, DetailsCardShape10)
                    selected -> Modifier.background(CineArkGlassFillWarm.copy(alpha = 0.72f), DetailsCardShape10)
                    else -> Modifier.background(CineArkGlassHighlight, DetailsCardShape10)
                },
            )
            .then(
                when {
                    focused -> Modifier.border(2.dp, DetailsSidePanelFocusBorder, DetailsCardShape10)
                    selected -> Modifier.border(1.dp, DetailsAccentGold.copy(alpha = 0.45f), DetailsCardShape10)
                    else -> Modifier
                },
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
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
            Text(
                text = secondary,
                style = MaterialTheme.typography.bodySmall,
                color = if (focused) DetailsSidePanelFocusSubText.copy(alpha = 0.85f) else ArkTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
