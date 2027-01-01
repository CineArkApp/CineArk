package app.cineark.tv.core.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.R

// —— CineArk TV 端影院毛玻璃卡片风视觉令牌（v3 暖曜石暗色提亮 + 琥珀金边统一版）——
internal val CinemaCanvasBgBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to CineArkCanvasElevated,
        0.52f to CineArkBg,
        1.0f to Color(0xFF090B10),
    ),
)

internal val CinemaGlassCardBrush = Brush.verticalGradient(
    colors = listOf(
        Color(0xFF1A1E2A).copy(alpha = 0.88f),
        Color(0xFF121620).copy(alpha = 0.95f),
    ),
)

internal val CinemaGlassPanelBrush = Brush.verticalGradient(
    colors = listOf(
        Color(0xFF181D29).copy(alpha = 0.97f),
        Color(0xFF0F131C).copy(alpha = 0.99f),
    ),
)

/** 通透亮暖玻璃：用于当前服务器、激活路线、已选筛选与未获焦主操作按钮。 */
internal val CinemaGlassWarmBrush = Brush.linearGradient(
    colors = listOf(
        Color(0xFF332A1D).copy(alpha = 0.90f),
        Color(0xFF231F1D).copy(alpha = 0.90f),
    ),
)

internal val CinemaGlassWarmBorder = CineArkPrimary.copy(alpha = 0.45f)

/** TV 端统一暖曜石微金暗色提亮聚焦令牌（全站统一暗底提亮 + 2dp 琥珀金边，绝不反白刺眼）。 */
internal val TvCinemaFocusFill = CineArkFocusSurfaceStrong
internal val TvCinemaFocusContent = CineArkFocusText
internal val TvCinemaFocusSubContent = CineArkFocusSubText
internal val TvCinemaFocusBorder = CineArkFocusBorder
internal val TvCinemaFocusGlassBrush = Brush.linearGradient(
    colors = listOf(
        CineArkFocusSurface.copy(alpha = 0.98f),
        CineArkFocusSurfaceEnd.copy(alpha = 0.96f),
    ),
)

internal val CinemaGlassDangerBrush = Brush.linearGradient(
    colors = listOf(
        Color(0xFF2E171D).copy(alpha = 0.86f),
        Color(0xFF201217).copy(alpha = 0.90f),
    ),
)

internal val CinemaGlassDangerBorder = CineArkError.copy(alpha = 0.28f)
internal val CinemaDangerFocusBg = Color(0xFFD9383A)
internal val CinemaDangerFocusBorder = Color(0xFFFFD6D6)
internal val CinemaPrimaryFocusBorder = Color(0xFFFFF4CE)
internal val CinemaWarmText = Color(0xFFFFF4CE)
internal val CinemaAccentPurple = Color(0xFFC084FC)
internal val CinemaModalBackdropScrim = Color(0xD6060911)
/** 玻璃卡片内柔和分割线（6% 瓷白，避免误用 CineArkGlassBorder.copy(alpha=...) 变成高亮白线）。 */
internal val CineArkGlassDivider = CineArkOnDark.copy(alpha = 0.06f)
internal val CinemaInputFieldIdleBg = CineArkBg.copy(alpha = 0.62f)
internal val CinemaInputFieldFocusedBg = CineArkFocusSurface.copy(alpha = 0.98f)
internal val CinemaInputPlaceholderColor = CineArkTextSubtle
internal val CinemaInputPlaceholderFocusedColor = CineArkFocusSubText.copy(alpha = 0.78f)
internal val CinemaPanelTopFadeBrush = Brush.verticalGradient(
    listOf(Color(0xFF181E2D), Color(0xFF181E2D).copy(alpha = 0f)),
)
internal val CinemaPanelBottomFadeBrush = Brush.verticalGradient(
    listOf(Color(0xFF10141F).copy(alpha = 0f), Color(0xFF10141F)),
)

internal val CinemaGoldButtonBrush = Brush.horizontalGradient(
    colors = listOf(
        Color(0xFFFFE08A),
        CineArkPrimary,
        Color(0xFFE59619),
    ),
)

internal val CinemaCardShape = RoundedCornerShape(18.dp)
internal val CinemaRowShape = RoundedCornerShape(13.dp)
internal val CinemaIconBadgeShape = RoundedCornerShape(10.dp)
internal val CinemaButtonShape = RoundedCornerShape(12.dp)
internal val CinemaChipShape = RoundedCornerShape(11.dp)
internal val CinemaPillShape = RoundedCornerShape(percent = 50)
internal val TvCinemaFocusScaleSpec = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 700f,
)

@Composable
internal fun CinemaAmbientBackdrop(
    modifier: Modifier = Modifier,
    glowBrush: Brush? = null,
) {
    Box(modifier = modifier.fillMaxSize().background(CinemaCanvasBgBrush)) {
        if (glowBrush != null) {
            Box(modifier = Modifier.fillMaxSize().background(glowBrush))
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val radius = (size.maxDimension * 0.62f).coerceAtLeast(1f)
                        val brush = Brush.radialGradient(
                            colors = listOf(
                                CineArkPrimary.copy(alpha = 0.14f),
                                CineArkAccent.copy(alpha = 0.04f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.5f, size.height * 0.12f),
                            radius = radius,
                        )
                        onDrawBehind { drawRect(brush = brush) }
                    },
            )
        }
    }
}

@Composable
internal fun CinemaGlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = CinemaCardShape,
    warm: Boolean = false,
    danger: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    verticalSpacing: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val bg = when {
        danger -> CinemaGlassDangerBrush
        warm -> CinemaGlassWarmBrush
        else -> CinemaGlassCardBrush
    }
    val border = when {
        danger -> CinemaGlassDangerBorder
        warm -> CinemaGlassWarmBorder
        else -> CineArkGlassBorder
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(bg, shape)
            .border(1.dp, border, shape)
            .padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(verticalSpacing),
        content = content,
    )
}

@Composable
internal fun CinemaIconBadge(
    icon: ImageVector,
    tint: Color = CineArkGoldLight,
    containerColor: Color = tint.copy(alpha = 0.16f),
    borderColor: Color = tint.copy(alpha = 0.36f),
    size: Dp = 34.dp,
    iconSize: Dp = 18.dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(size)
            .background(containerColor, CinemaIconBadgeShape)
            .border(1.dp, borderColor, CinemaIconBadgeShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
internal fun CinemaStatusPill(
    text: String,
    tint: Color = CineArkGoldLight,
    containerColor: Color = tint.copy(alpha = 0.18f),
    borderColor: Color = tint.copy(alpha = 0.42f),
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .background(containerColor, CinemaPillShape)
            .border(1.dp, borderColor, CinemaPillShape)
            .padding(horizontal = 9.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
            fontWeight = FontWeight.SemiBold,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun CinemaBrandBadge(
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .background(Color.White.copy(alpha = 0.07f), CinemaPillShape)
            .border(1.dp, CineArkGlassBorder, CinemaPillShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Image(
            painter = painterResource(R.drawable.ic_cineark_mark),
            contentDescription = "CineArk",
            modifier = Modifier
                .size(18.dp)
                .clip(RoundedCornerShape(5.dp)),
        )
        Text(
            text = "CINEARK",
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 12.sp,
                letterSpacing = 1.6.sp,
            ),
            fontWeight = FontWeight.ExtraBold,
            color = CineArkGoldLight,
            maxLines = 1,
        )
    }
}

/** TV 端「焦点即点亮」琥珀金主按钮：未获焦克制暖金玻璃，获焦才点亮高饱和琥珀金渐变 + 深黑粗字。 */
@Composable
internal fun TvCinemaPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    leadingIcon: ImageVector? = null,
    height: Dp = 46.dp,
) {
    var focused by remember { mutableStateOf(false) }
    val active = enabled && !loading
    val lit = focused && (active || loading)
    val scaleState = animateFloatAsState(
        targetValue = if (focused && active) 1.04f else 1f,
        animationSpec = TvCinemaFocusScaleSpec,
        label = "tvPrimaryBtnScale",
    )
    Box(
        modifier = modifier
            .height(height)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .then(
                when {
                    !active && !loading -> Modifier
                        .background(CineArkSurfaceDisabled, CinemaButtonShape)
                    focused -> Modifier
                        .background(CinemaGoldButtonBrush, CinemaButtonShape)
                        .border(2.dp, CinemaPrimaryFocusBorder, CinemaButtonShape)
                    else -> Modifier
                        .background(CinemaGlassWarmBrush, CinemaButtonShape)
                        .border(1.dp, CinemaGlassWarmBorder, CinemaButtonShape)
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                enabled = enabled || loading,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { if (active) onClick() },
            )
            .padding(horizontal = 22.dp),
        contentAlignment = Alignment.Center,
    ) {
        val contentTint = when {
            !active && !loading -> CineArkTextDim
            lit -> ArkTextOnGold
            else -> CineArkGoldLight
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (loading) {
                CircularProgressIndicator(
                    color = contentTint,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp),
                )
            } else if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = contentTint,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp),
                fontWeight = if (lit) FontWeight.Bold else FontWeight.SemiBold,
                color = contentTint,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/** TV 端毛玻璃次级按钮：统一暖曜石微金暗色提亮 + 2dp 琥珀金边，不反白刺眼。 */
@Composable
internal fun TvCinemaSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    warm: Boolean = false,
    showIdleBorder: Boolean = true,
    leadingIcon: ImageVector? = null,
    loading: Boolean = false,
    height: Dp = 44.dp,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused && enabled) 1.04f else 1f,
        animationSpec = TvCinemaFocusScaleSpec,
        label = "tvSecondaryBtnScale",
    )
    Box(
        modifier = modifier
            .height(height)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .then(
                when {
                    focused -> Modifier
                        .background(TvCinemaFocusGlassBrush, CinemaButtonShape)
                        .border(2.dp, TvCinemaFocusBorder, CinemaButtonShape)
                    warm -> Modifier
                        .background(CinemaGlassWarmBrush, CinemaButtonShape)
                        .border(1.dp, CinemaGlassWarmBorder, CinemaButtonShape)
                    else -> Modifier
                        .background(CineArkGlassHighlight, CinemaButtonShape)
                        .then(if (showIdleBorder) Modifier.border(1.dp, CineArkGlassBorder, CinemaButtonShape) else Modifier)
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (loading) {
                CircularProgressIndicator(
                    color = CineArkGoldLight,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(15.dp),
                )
            } else if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = when {
                        !enabled -> CineArkTextDim
                        focused || warm -> CineArkGoldLight
                        else -> ArkTextPrimary
                    },
                    modifier = Modifier.size(17.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                fontWeight = if (focused || warm) FontWeight.Bold else FontWeight.Medium,
                color = when {
                    !enabled -> CineArkTextDim
                    focused -> TvCinemaFocusContent
                    warm -> CinemaWarmText
                    else -> ArkTextPrimary
                },
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
internal fun CinemaErrorBanner(
    text: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(CineArkError.copy(alpha = 0.15f), CinemaRowShape)
            .border(1.dp, CineArkError.copy(alpha = 0.44f), CinemaRowShape)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
            color = CineArkErrorSoft,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
