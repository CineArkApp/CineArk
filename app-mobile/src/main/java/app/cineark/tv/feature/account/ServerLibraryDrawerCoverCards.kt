package app.cineark.tv.feature.account

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkTextOnFocusMuted
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.optimizeCardImageUrl
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.core.ui.theme.CineArkBeamBrush
import app.cineark.tv.core.ui.theme.CineArkGoldBrush
import app.cineark.tv.core.ui.theme.DashboardLibraryTileBrush
import app.cineark.tv.core.ui.theme.ResumePillShape

/** 抽屉内 2:1 媒体库原图封面卡片（对齐首页 2:1 媒体库卡片风格）。 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun DrawerLibraryCoverCard(
    view: MediaLibraryView,
    blockLeft: Boolean,
    blockRight: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val optimizedUrl = remember(view.imageUrl) {
        optimizeCardImageUrl(view.imageUrl, ArkCardMetrics.LandscapeImageMaxWidth)
    }
    var loadFailed by remember(optimizedUrl) { mutableStateOf(false) }
    val highlighted = focused || (profile.useHoverEffects && hovered)
    val scaleState = animateFloatAsState(
        targetValue = when {
            highlighted -> 1.04f
            pressed && profile.useTouchRipple -> 0.97f
            else -> 1f
        },
        animationSpec = FocusScaleSpec,
        label = "drawerLibCardScale",
    )
    Box(
        modifier = modifier
            .aspectRatio(2f / 1f)
            .zIndex(if (highlighted) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .focusProperties {
                if (blockLeft) left = FocusRequester.Cancel
                if (blockRight) right = FocusRequester.Cancel
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(DrawerLibraryCardShape)
            .background(DashboardLibraryTileBrush, DrawerLibraryCardShape)
            .border(
                width = if (highlighted) 2.dp else 1.dp,
                color = if (highlighted) CineArkGoldLight else CineArkGlassBorder.copy(alpha = 0.72f),
                shape = DrawerLibraryCardShape,
            )
            .arkInteractive(onClick = onClick, interactionSource = interactionSource),
    ) {
        if (!optimizedUrl.isNullOrBlank() && !loadFailed) {
            AsyncImage(
                model = optimizedUrl,
                contentDescription = view.name,
                contentScale = ContentScale.Crop,
                onSuccess = { success ->
                    ImagePaletteExtractor.cacheFromCoilImageAsync(optimizedUrl, success.result.image)
                },
                onError = { loadFailed = true },
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(DrawerLibraryCardScrim),
            )
        } else {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 9.dp, top = 9.dp)
                    .width(20.dp)
                    .height(2.5.dp)
                    .clip(ResumePillShape)
                    .background(CineArkBeamBrush),
            )
        }
        Text(
            text = view.name,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, lineHeight = 15.sp),
            fontWeight = FontWeight.SemiBold,
            color = if (highlighted) CineArkGoldLight else ArkTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 9.dp, vertical = 7.dp),
        )
        if (highlighted) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(CineArkPrimary),
            )
        }
    }
}

/** 抽屉媒体库第 6 格 2:1 溢出卡：「其余 N 个 ›」+ 副文「共 M 个媒体库」。 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun DrawerMoreLibrariesCard(
    remainingCount: Int,
    totalCount: Int,
    blockLeft: Boolean,
    blockRight: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val highlighted = focused || (profile.useHoverEffects && hovered)
    val scaleState = animateFloatAsState(
        targetValue = when {
            highlighted -> 1.04f
            pressed && profile.useTouchRipple -> 0.97f
            else -> 1f
        },
        animationSpec = FocusScaleSpec,
        label = "drawerMoreLibScale",
    )
    Box(
        modifier = modifier
            .aspectRatio(2f / 1f)
            .zIndex(if (highlighted) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .focusProperties {
                if (blockLeft) left = FocusRequester.Cancel
                if (blockRight) right = FocusRequester.Cancel
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(DrawerLibraryCardShape)
            .then(
                if (highlighted) {
                    Modifier
                        .background(CineArkGoldBrush, DrawerLibraryCardShape)
                        .border(2.dp, CineArkGoldLight, DrawerLibraryCardShape)
                } else {
                    Modifier
                        .background(CineArkGlassFillWarm, DrawerLibraryCardShape)
                        .border(1.dp, CineArkPrimary.copy(alpha = 0.48f), DrawerLibraryCardShape)
                },
            )
            .arkInteractive(onClick = onClick, interactionSource = interactionSource)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "其余 $remainingCount 个 ›",
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                fontWeight = FontWeight.Bold,
                color = if (highlighted) ArkFocusText else CineArkGoldLight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "共 $totalCount 个媒体库",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                color = if (highlighted) CineArkTextOnFocusMuted else ArkTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 抽屉内媒体库加载失败内联磨砂重试卡。 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun DrawerLibraryRetryCard(
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .focusProperties {
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(DrawerLibraryCardShape)
            .then(
                if (focused) {
                    Modifier
                        .background(CineArkGoldBrush, DrawerLibraryCardShape)
                        .border(1.5.dp, CineArkGoldLight, DrawerLibraryCardShape)
                } else {
                    Modifier
                        .background(CineArkGlassHighlight, DrawerLibraryCardShape)
                        .border(1.dp, CineArkGlassBorder, DrawerLibraryCardShape)
                },
            )
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Refresh,
            contentDescription = "重试",
            tint = if (focused) ArkFocusText else CineArkGoldLight,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = "目录加载超时 · 点击重试",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) ArkFocusText else ArkTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun DrawerFooterButton(
    text: String,
    blockLeft: Boolean,
    blockRight: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.03f else 1f,
        animationSpec = FocusScaleSpec,
        label = "drawerFooterBtnScale",
    )
    Box(
        modifier = modifier
            .height(40.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .focusProperties {
                if (blockLeft) left = FocusRequester.Cancel
                if (blockRight) right = FocusRequester.Cancel
                down = FocusRequester.Cancel
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(DrawerFooterButtonShape)
            .then(
                if (focused) {
                    Modifier
                        .background(CineArkGoldBrush, DrawerFooterButtonShape)
                        .border(1.dp, CineArkGoldLight, DrawerFooterButtonShape)
                } else {
                    Modifier
                        .background(CineArkGlassHighlight, DrawerFooterButtonShape)
                        .border(1.dp, CineArkGlassBorder, DrawerFooterButtonShape)
                },
            )
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) ArkFocusText else ArkTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
