package app.cineark.tv.feature.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.CineArkBorderSubtle
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkScrimSolid
import app.cineark.tv.feature.server.LibraryItem
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay

internal val PlayerTrackShape3 = RoundedCornerShape(3.dp)
internal val PlayerThumbShape10 = RoundedCornerShape(10.dp)
internal val PlayerCardShape14 = RoundedCornerShape(14.dp)
internal val PlayerCardShape16 = RoundedCornerShape(16.dp)
internal val PlayerCardShape18 = RoundedCornerShape(18.dp)
internal val PlayerLoadingScrimBrush = Brush.verticalGradient(
    colors = listOf(CineArkScrimSolid.copy(alpha = 0.60f), CineArkScrimSolid.copy(alpha = 0.80f)),
)
internal val PlayerSeekThumbScrimBrush = Brush.verticalGradient(
    listOf(Color.Transparent, CineArkScrimSolid.copy(alpha = 0.85f)),
)
internal val PlayerSeekBarScrimBrush = Brush.verticalGradient(
    colors = listOf(Color.Transparent, CineArkScrimSolid.copy(alpha = 0.90f)),
)

/** 启动/二次缓冲遮罩。 */
@Composable
internal fun PlayerLoadingOverlay(
    title: String,
    subtitle: String,
    backdropUrl: String?,
    fullCover: Boolean,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (fullCover) {
            Box(Modifier.fillMaxSize().background(ArkBgDeep))
            if (!backdropUrl.isNullOrBlank()) {
                AsyncImage(
                    model = backdropUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().alpha(0.24f),
                )
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(PlayerLoadingScrimBrush),
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(44.dp))
                Text(
                    text = title.ifBlank { "正在播放" },
                    style = MaterialTheme.typography.titleLarge,
                    color = OsdTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 64.dp),
                )
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = OsdTextSecondary)
            }
        } else {
            Row(
                modifier = Modifier
                    .clip(PlayerPillShape)
                    .background(CineArkGlassFillStrong)
                    .border(1.dp, CineArkGlassBorder, PlayerPillShape)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp, modifier = Modifier.size(20.dp))
                Text(subtitle, style = MaterialTheme.typography.labelLarge, color = OsdTextPrimary)
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
internal fun PlayerErrorOverlay(
    errorMessage: String,
    onRetry: () -> Unit,
    onRetryFfmpeg: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val retryFocus = remember { FocusRequester() }
    var overlayHasFocus by remember { mutableStateOf(false) }
    val latestOverlayHasFocus by rememberUpdatedState(overlayHasFocus)
    LaunchedEffect(profile.isTv, errorMessage) {
        if (!profile.isTv) return@LaunchedEffect
        for (attempt in 0 until 8) {
            withFrameNanos { }
            val ok = runCatching { retryFocus.requestFocus() }.isSuccess
            withFrameNanos { }
            if (ok && latestOverlayHasFocus) break
            if (attempt >= 3) kotlinx.coroutines.delay(16)
        }
    }
    Column(
        modifier = modifier
            .then(
                if (profile.isTv) {
                    Modifier.widthIn(min = 380.dp, max = 560.dp)
                } else {
                    Modifier.fillMaxWidth(0.90f).widthIn(max = 460.dp)
                },
            )
            .clip(PlayerCardShape18)
            .background(CineArkGlassFillStrong)
            .border(1.dp, CineArkGlassBorder, PlayerCardShape18)
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup()
            .onFocusChanged { overlayHasFocus = it.hasFocus }
            .padding(horizontal = if (profile.isTv) 28.dp else 20.dp, vertical = if (profile.isTv) 24.dp else 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("播放失败", style = MaterialTheme.typography.titleLarge, color = Color.White)
        Text(
            errorMessage,
            style = MaterialTheme.typography.bodySmall,
            color = OsdTextSecondary,
            maxLines = if (profile.isTv) 4 else 6,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PlayerPillButton(label = "重试", icon = Icons.Rounded.Refresh, focusRequester = retryFocus, onClick = onRetry)
            PlayerPillButton(label = "软解重试", onClick = onRetryFfmpeg)
            PlayerPillButton(label = "返回", onClick = onBack)
        }
    }
}

@Composable
internal fun PlayerPillButton(
    label: String,
    icon: ImageVector? = null,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = PlayerFocusScaleSpec,
        label = "playerPillScale",
    )
    Row(
        modifier = Modifier
            .height(36.dp)
            .widthIn(min = 88.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(PlayerPillShape)
            .background(if (focused) OsdCircleFocus else Color.White.copy(alpha = 0.16f))
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) CineArkGoldLight else Color.White.copy(alpha = 0.16f),
                shape = PlayerPillShape,
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (focused) CineArkGoldLight else Color.White,
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
            color = if (focused) OsdCircleIconOnFocus else Color.White,
        )
    }
}

@Composable
internal fun SkipIntroFloatingPill(
    label: String,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
    onDismiss: () -> Unit,
    onOpenOsd: () -> Unit,
    onToggleHud: () -> Unit,
    onSeekStep: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = PlayerFocusScaleSpec,
        label = "skipPillScale",
    )
    Row(
        modifier = modifier
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(PlayerPillShape)
            .background(if (focused) OsdCircleFocus else CineArkGlassFillStrong)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) CineArkGoldLight else CineArkBorderSubtle,
                shape = PlayerPillShape,
            )
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionDown -> { onOpenOsd(); true }
                    Key.DirectionUp -> { onToggleHud(); true }
                    Key.DirectionLeft -> { onSeekStep(-1); true }
                    Key.DirectionRight -> { onSeekStep(1); true }
                    Key.Escape -> { onDismiss(); true }
                    else -> false
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .focusable()
            .height(34.dp)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.SkipNext,
            contentDescription = null,
            tint = if (focused) OsdCircleIconOnFocus else Color.White,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) OsdCircleIconOnFocus else Color.White,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun NextEpisodeCountdownCard(
    nextEpisode: LibraryItem,
    countdownSec: Int,
    onPlayNow: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val playNowFocus = remember { FocusRequester() }
    LaunchedEffect(profile.isTv) {
        if (!profile.isTv) return@LaunchedEffect
        for (attempt in 0 until 8) {
            withFrameNanos { }
            if (runCatching { playNowFocus.requestFocus() }.isSuccess) break
            if (attempt >= 3) delay(16)
        }
    }
    Column(
        modifier = modifier
            .then(
                if (profile.isTv) {
                    Modifier.width(310.dp)
                } else {
                    Modifier.fillMaxWidth(0.88f).widthIn(max = 310.dp)
                },
            )
            .clip(PlayerCardShape16)
            .background(CineArkGlassFillStrong)
            .border(1.dp, CineArkGlassBorder, PlayerCardShape16)
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup()
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("${countdownSec}s 后播放下一集", style = MaterialTheme.typography.labelMedium, color = OsdAccentGold)
        val epPrefix = nextEpisode.indexNumber?.let { "第 $it 集" } ?: "下一集"
        Text(
            text = "$epPrefix · ${nextEpisode.name}",
            style = MaterialTheme.typography.titleSmall,
            color = OsdTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PlayerPillButton(label = "立即播放", icon = Icons.Rounded.PlayArrow, focusRequester = playNowFocus, onClick = onPlayNow)
            PlayerPillButton(label = "取消", onClick = onCancel)
        }
    }
}

