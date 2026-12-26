package app.cineark.tv.feature.details

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGlassHighlightStrong
import app.cineark.tv.core.ui.theme.CineArkSurfaceDisabled
import app.cineark.tv.core.ui.theme.CineArkTextBody

@Composable
internal fun CreditMiniRow(label: String, value: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = ArkTextSecondary,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = CineArkTextBody,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 方案 B 起播前预选毛玻璃胶囊（高 34dp，左侧图标 + 规格文案 + 右侧下拉三角）。 */
@Composable
internal fun DetailsSelectorCapsule(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    idleBorderColor: Color = CineArkGlassBorderStrong,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.05f else 1f,
        animationSpec = DetailsFocusScaleSpec,
        label = "detailsSelScale",
    )
    Row(
        modifier = modifier
            .height(34.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(DetailsPillShape)
            .background(if (focused) ArkFocusBg else CineArkGlassFill)
            .border(
                width = if (focused) 1.5.dp else 1.dp,
                color = if (focused) Color.White else idleBorderColor,
                shape = DetailsPillShape,
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(start = 12.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (focused) ArkFocusText else ArkTextPrimary,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) ArkFocusText else ArkTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = null,
            tint = if (focused) ArkFocusText else ArkTextSecondary,
            modifier = Modifier.size(16.dp),
        )
    }
}

/** 主按钮药丸：矢量 Play 图标；聚焦=纯白发光底+深黑字，未聚焦=通透毛玻璃底+白字。 */
@Composable
internal fun DetailsPrimaryPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused && enabled) 1.06f else 1f,
        animationSpec = DetailsFocusScaleSpec,
        label = "detailsPrimaryScale",
    )
    Row(
        modifier = modifier
            .height(46.dp)
            .zIndex(if (focused && enabled) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(DetailsPillShape)
            .background(
                when {
                    !enabled -> CineArkSurfaceDisabled
                    focused -> ArkFocusBg
                    else -> CineArkGlassHighlightStrong
                },
            )
            .border(
                width = if (focused && enabled) 2.dp else 1.dp,
                color = if (focused && enabled) Color.White else CineArkGlassBorderStrong,
                shape = DetailsPillShape,
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.PlayArrow,
            contentDescription = null,
            tint = when {
                !enabled -> ArkTextSecondary
                focused -> ArkFocusText
                else -> Color.White
            },
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
            fontWeight = FontWeight.Bold,
            color = when {
                !enabled -> ArkTextSecondary
                focused -> ArkFocusText
                else -> Color.White
            },
        )
    }
}

/** 毛玻璃圆形图标键（收藏/已看/跨服搜源）。 */
@Composable
internal fun DetailsIconButton(
    icon: ImageVector,
    contentDescription: String,
    activeTint: Color? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.10f else 1f,
        animationSpec = DetailsFocusScaleSpec,
        label = "detailsIconScale",
    )
    Box(
        modifier
            .size(46.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .background(if (focused) ArkFocusBg else DetailsGlassBg)
            .border(1.dp, if (focused) Color.White else DetailsGlassBorder, CircleShape)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = when {
                focused -> ArkFocusText
                activeTint != null -> activeTint
                else -> Color.White
            },
            modifier = Modifier.size(21.dp),
        )
    }
}
