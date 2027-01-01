package app.cineark.tv.feature.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkControlIdle
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.CineArkScrimSolid
import coil3.compose.AsyncImage

internal val TopBarGlassBg = CineArkGlassFill
internal val TopBarGlassBorder = CineArkGlassBorder
internal val TopBarTextShadow = Shadow(
    color = CineArkScrimSolid.copy(alpha = 0.72f),
    offset = Offset(0f, 1.5f),
    blurRadius = 8f,
)

/**
 * 顶栏统一磨砂/琥珀金聚焦胶囊壳（绘制层 `graphicsLayer` 读取缩放状态，消除 60fps 聚焦重组）。
 */
@Composable
internal fun DashboardTopBarGlassPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    canFocus: Boolean = true,
    focusedScale: Float = 1.05f,
    selected: Boolean = false,
    idleGlass: Boolean = true,
    showFocusGlow: Boolean = false,
    selectedBorderAlpha: Float = 0.48f,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) focusedScale else 1f,
        animationSpec = TopBarScaleSpec,
        label = "topBarPillScale",
    )
    Box(
        modifier = modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .then(
                if (showFocusGlow) {
                    Modifier.drawBehind {
                        if (focused) {
                            val spread = 6.dp.toPx()
                            val r = ArkCardMetrics.DockItemCornerRadius.toPx() + spread * 0.5f
                            drawRoundRect(
                                color = CineArkPrimary.copy(alpha = 0.24f),
                                topLeft = Offset(-spread * 0.6f, -spread * 0.6f),
                                size = Size(
                                    width = size.width + spread * 1.2f,
                                    height = size.height + spread * 1.2f,
                                ),
                                cornerRadius = CornerRadius(r, r),
                            )
                        }
                    }
                } else {
                    Modifier
                },
            )
            .then(
                when {
                    focused -> Modifier
                        .background(ArkFocusBg, TopBarItemShape)
                        .border(2.dp, CineArkGoldLight, TopBarItemShape)
                    selected -> Modifier
                        .background(CineArkGlassFillWarm, TopBarItemShape)
                        .then(
                            if (selectedBorderAlpha > 0f) {
                                Modifier.border(1.dp, CineArkPrimary.copy(alpha = selectedBorderAlpha), TopBarItemShape)
                            } else {
                                Modifier
                            },
                        )
                    idleGlass -> Modifier
                        .background(TopBarGlassBg, TopBarItemShape)
                        .border(1.dp, TopBarGlassBorder, TopBarItemShape)
                    else -> Modifier
                },
            )
            .clip(TopBarItemShape)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .focusProperties { this.canFocus = canFocus }
            .clickable(
                enabled = canFocus,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        content(focused)
    }
}

/** 顶栏左侧只标识当前账号和服务器，不暗示连接状态。 */
@Composable
internal fun DashboardServerIdentityChip(
    label: String?,
    avatarUrl: String?,
    modifier: Modifier = Modifier,
    canFocus: Boolean = true,
    onClick: () -> Unit,
) {
    val parsedEmoji = remember(avatarUrl) {
        app.cineark.tv.core.auth.model.AccountAvatarPresets.parseEmojiAvatarUri(avatarUrl)
    }
    val optimizedAvatarUrl = remember(avatarUrl) { optimizeCardImageUrl(avatarUrl, 128) }
    var avatarLoaded by remember(optimizedAvatarUrl) { mutableStateOf(false) }
    var avatarFailed by remember(optimizedAvatarUrl) { mutableStateOf(false) }
    val hasVisualAvatar = parsedEmoji != null || (!optimizedAvatarUrl.isNullOrBlank() && avatarLoaded && !avatarFailed)
    val displayText = label?.trim()?.takeIf { it.isNotEmpty() } ?: "账号"

    DashboardTopBarGlassPill(
        onClick = onClick,
        canFocus = canFocus,
        modifier = modifier
            .height(36.dp)
            .widthIn(max = 176.dp),
    ) { focused ->
        Row(
            modifier = Modifier.padding(start = 5.dp, end = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(25.dp)
                    .clip(CircleShape)
                    .background(
                        if (focused && !hasVisualAvatar) CineArkBg.copy(alpha = 0.14f) else CineArkControlIdle,
                    )
                    .border(
                        width = 1.dp,
                        color = if (focused) CineArkBg.copy(alpha = 0.25f) else CineArkPrimary.copy(alpha = 0.50f),
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (!hasVisualAvatar) {
                    Icon(
                        imageVector = Icons.Filled.AccountCircle,
                        contentDescription = "账号",
                        tint = if (focused) ArkFocusText else ArkTextPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (parsedEmoji != null) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color(parsedEmoji.second)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = parsedEmoji.first, fontSize = 13.sp)
                    }
                } else if (!optimizedAvatarUrl.isNullOrBlank() && !avatarFailed) {
                    AsyncImage(
                        model = optimizedAvatarUrl,
                        contentDescription = "账号",
                        contentScale = ContentScale.Crop,
                        onSuccess = { avatarLoaded = true },
                        onError = { avatarFailed = true },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Text(
                text = displayText,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp,
                ),
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                color = if (focused) ArkFocusText else ArkTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 顶栏右侧：CineArk 方圆磨砂工具按钮（设置）。 */
@Composable
internal fun DashboardGlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    canFocus: Boolean = true,
    onClick: () -> Unit,
) {
    DashboardTopBarGlassPill(
        onClick = onClick,
        canFocus = canFocus,
        focusedScale = 1.07f,
        modifier = modifier.size(36.dp),
    ) { focused ->
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (focused) ArkFocusText else ArkTextPrimary,
            modifier = Modifier.size(18.dp),
        )
    }
}
