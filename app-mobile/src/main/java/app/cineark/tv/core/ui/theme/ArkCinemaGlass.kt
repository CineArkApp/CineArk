package app.cineark.tv.core.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import app.cineark.tv.R
import app.cineark.tv.core.ui.adaptive.arkInteractive

// —— CineArk 影院毛玻璃卡片风视觉令牌（v2 提亮通透版）——
internal val CinemaCanvasBgBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to CineArkCanvasElevated,
        0.52f to CineArkBg,
        1.0f to Color(0xFF090B10),
    ),
)

internal val CinemaTopAmbientBrush = Brush.radialGradient(
    colors = listOf(
        CineArkPrimary.copy(alpha = 0.14f),
        CineArkAccent.copy(alpha = 0.04f),
        Color.Transparent,
    ),
    radius = 960f,
)

internal val CinemaGlassCardBrush = Brush.verticalGradient(
    colors = listOf(
        Color(0xFF1A1E2A).copy(alpha = 0.88f),
        Color(0xFF121620).copy(alpha = 0.95f),
    ),
)

internal val CinemaGlassPanelBrush = Brush.verticalGradient(
    colors = listOf(
        Color(0xFF181D29).copy(alpha = 0.95f),
        Color(0xFF0F131C).copy(alpha = 0.98f),
    ),
)

/** 通透亮暖玻璃（与 TV 端暖曜石微金同源）：用于激活服务器、当前线路、已选筛选与预览台。 */
internal val CinemaGlassWarmBrush = Brush.linearGradient(
    colors = listOf(
        Color(0xFF332A1D).copy(alpha = 0.90f),
        Color(0xFF231F1D).copy(alpha = 0.90f),
    ),
)

internal val CinemaGlassWarmBorder = CineArkPrimary.copy(alpha = 0.45f)

internal val CinemaGlassDangerBrush = Brush.linearGradient(
    colors = listOf(
        Color(0xFF2E171D).copy(alpha = 0.86f),
        Color(0xFF201217).copy(alpha = 0.90f),
    ),
)

internal val CinemaGlassDangerBorder = CineArkError.copy(alpha = 0.28f)
internal val CinemaDangerFocusBg = Color(0xFFD9383A)
internal val CinemaPrimaryPressBorder = Color(0xFFFFF4CE)
internal val CinemaWarmText = Color(0xFFFFF4CE)
private val MobilePressScaleSpec = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 800f,
)
internal val CinemaAccentPurple = Color(0xFFC084FC)
internal val CinemaAccentPurpleSoft = Color(0xFFE9D5FF)
/** 第三方透明图标库暗玻璃底托色与低饱和影院头像渐变兜底。 */
internal val CinemaAvatarBackdrop = Color(0xFF171B25)
internal val CinemaAvatarFallbackPalettes: List<List<Color>> = listOf(
    listOf(Color(0xFF5C3A1D), Color(0xFF281912)),
    listOf(Color(0xFF1B3B5A), Color(0xFF101C2C)),
    listOf(Color(0xFF5A213C), Color(0xFF24111E)),
    listOf(Color(0xFF1D443B), Color(0xFF10201E)),
    listOf(Color(0xFF392B52), Color(0xFF1A1628)),
)
/** 曜石琥珀金悬浮菜单/下拉卡片三段深色玻璃基底。 */
internal val CinemaFloatingCardBgTop = Color(0xFF1B1816).copy(alpha = 0.975f)
internal val CinemaFloatingCardBgMid = Color(0xFF13151D).copy(alpha = 0.985f)
internal val CinemaFloatingCardBgBottom = Color(0xFF0E1016).copy(alpha = 0.992f)
/** 详情页片源/跨服候选条目常规态与选中态底色。 */
internal val CinemaSelectionRowSelectedBg = Color(0xFF282117)
internal val CinemaSelectionRowIdleBg = Color(0xFF1A202D)
/** 内联杜比视界风险等级徽章外框底色。 */
internal val CinemaDvWarnBadgeBg = Color(0xFF241D14).copy(alpha = 0.82f)
internal val CinemaDvInfoBadgeBg = Color(0xFF121A28).copy(alpha = 0.82f)
/** 玻璃卡片内柔和分割线（6% 瓷白，避免误用 CineArkGlassBorder.copy(alpha=...) 变成高亮白线）。 */
internal val CineArkGlassDivider = CineArkOnDark.copy(alpha = 0.06f)
internal val CinemaInputFieldIdleBg = CineArkBg.copy(alpha = 0.62f)
internal val CinemaInputFieldFocusedBg = CineArkFocusSurface.copy(alpha = 0.98f)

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
internal val CinemaButtonShape = RoundedCornerShape(13.dp)
internal val CinemaChipShape = RoundedCornerShape(11.dp)
internal val CinemaPillShape = RoundedCornerShape(percent = 50)

@Composable
internal fun CinemaAmbientBackdrop(
    modifier: Modifier = Modifier,
    glowBrush: Brush = CinemaTopAmbientBrush,
) {
    Box(modifier = modifier.fillMaxSize().background(CinemaCanvasBgBrush)) {
        Box(modifier = Modifier.fillMaxSize().background(glowBrush))
    }
}

@Composable
internal fun CinemaGlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = CinemaCardShape,
    warm: Boolean = false,
    danger: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(16.dp),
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
            .clip(shape)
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
    borderColor: Color = tint.copy(alpha = 0.34f),
    size: Dp = 34.dp,
    iconSize: Dp = 18.dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CinemaIconBadgeShape)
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
    containerColor: Color = tint.copy(alpha = 0.16f),
    borderColor: Color = tint.copy(alpha = 0.38f),
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(CinemaPillShape)
            .background(containerColor, CinemaPillShape)
            .border(1.dp, borderColor, CinemaPillShape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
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
            .clip(CinemaPillShape)
            .background(Color.White.copy(alpha = 0.06f), CinemaPillShape)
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
                fontSize = 11.5.sp,
                letterSpacing = 1.6.sp,
            ),
            fontWeight = FontWeight.ExtraBold,
            color = CineArkGoldLight,
            maxLines = 1,
        )
    }
}

@Composable
internal fun CinemaPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    leadingIcon: ImageVector? = null,
    height: Dp = 44.dp,
) {
    val active = enabled && !loading
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (pressed && active) 0.97f else 1f,
        animationSpec = MobilePressScaleSpec,
        label = "mobilePrimaryBtnScale",
    )
    Box(
        modifier = modifier
            .height(height)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(CinemaButtonShape)
            .then(
                if (active || loading) {
                    Modifier
                        .background(CinemaGoldButtonBrush, CinemaButtonShape)
                        .then(
                            if (pressed && active) Modifier.border(1.5.dp, CinemaPrimaryPressBorder, CinemaButtonShape)
                            else Modifier,
                        )
                } else {
                    Modifier
                        .background(CineArkSurfaceDisabled, CinemaButtonShape)
                        .border(1.dp, CineArkBorderSubtle, CinemaButtonShape)
                },
            )
            .clickable(
                enabled = active,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (loading) {
                CircularProgressIndicator(
                    color = ArkTextOnGold,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp),
                )
            } else if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = if (active) ArkTextOnGold else CineArkTextDim,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.5.sp),
                fontWeight = FontWeight.Bold,
                color = if (active || loading) ArkTextOnGold else CineArkTextDim,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
internal fun CinemaSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    warm: Boolean = false,
    leadingIcon: ImageVector? = null,
    height: Dp = 44.dp,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (pressed && enabled) 0.97f else 1f,
        animationSpec = MobilePressScaleSpec,
        label = "mobileSecondaryBtnScale",
    )
    val highlighted = warm || (pressed && enabled)
    Box(
        modifier = modifier
            .height(height)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(CinemaButtonShape)
            .then(
                if (highlighted) {
                    Modifier
                        .background(CinemaGlassWarmBrush, CinemaButtonShape)
                        .border(1.dp, if (pressed) CineArkGoldLight else CinemaGlassWarmBorder, CinemaButtonShape)
                } else {
                    Modifier
                        .background(CineArkGlassHighlight, CinemaButtonShape)
                        .border(1.dp, CineArkGlassBorder, CinemaButtonShape)
                },
            )
            .arkInteractive(enabled = enabled, interactionSource = interactionSource, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = if (warm) CineArkGoldLight else ArkTextPrimary,
                    modifier = Modifier.size(17.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
                fontWeight = if (warm) FontWeight.Bold else FontWeight.Medium,
                color = if (!enabled) CineArkTextDim else if (warm) CineArkGoldLight else ArkTextPrimary,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
internal fun CinemaCircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    iconSize: Dp = 18.dp,
    warm: Boolean = false,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .then(
                if (warm) {
                    Modifier
                        .background(CinemaGlassWarmBrush, CircleShape)
                        .border(1.dp, CinemaGlassWarmBorder, CircleShape)
                } else {
                    Modifier
                        .background(CineArkGlassHighlight, CircleShape)
                        .border(1.dp, CineArkGlassBorder, CircleShape)
                },
            )
            .arkInteractive(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (warm) CineArkGoldLight else ArkTextPrimary,
            modifier = Modifier.size(iconSize),
        )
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
            .clip(CinemaRowShape)
            .background(CineArkError.copy(alpha = 0.14f), CinemaRowShape)
            .border(1.dp, CineArkError.copy(alpha = 0.42f), CinemaRowShape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = CineArkErrorSoft,
        )
    }
}
