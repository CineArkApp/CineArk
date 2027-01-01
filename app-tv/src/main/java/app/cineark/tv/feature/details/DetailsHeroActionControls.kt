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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.rounded.Audiotrack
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.model.DvProfileRisk
import app.cineark.tv.core.model.classifyDvProfileRisk
import app.cineark.tv.core.model.formatDynamicRangeLabel
import app.cineark.tv.core.model.isDolbyVisionRange
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextOnGold
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkInfo
import app.cineark.tv.core.ui.theme.CineArkInfoSoft
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkSurfaceDisabled
import app.cineark.tv.core.ui.theme.CineArkTextBody
import app.cineark.tv.core.ui.theme.CineArkWarning
import app.cineark.tv.core.ui.theme.CineArkWarningSoft
import app.cineark.tv.core.ui.theme.CinemaGlassWarmBorder
import app.cineark.tv.core.ui.theme.CinemaGlassWarmBrush
import app.cineark.tv.core.ui.theme.CinemaGoldButtonBrush
import app.cineark.tv.core.ui.theme.CinemaPrimaryFocusBorder
import app.cineark.tv.feature.server.HeroLiveVersionSpec

private val DetailsLiveChipShape = RoundedCornerShape(7.dp)
private val DetailsInlineDvOuterShape = RoundedCornerShape(4.dp)
private val DetailsInlineDvInnerShape = RoundedCornerShape(3.dp)
private val DetailsFocusTooltipShape = RoundedCornerShape(6.dp)
private val DetailsLiveChipIdleBorder = CineArkPrimary.copy(alpha = 0.36f)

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
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 活规格栏内嵌紧凑型杜比视界双段微标（高 20dp，压缩内边距但不缩字）。 */
@Composable
private fun DetailsCompactDvSplitBadge(
    dvProfile: String?,
    videoRange: String?,
) {
    val secondaryTag: String?
    val risk: DvProfileRisk
    if (dvProfile != null) {
        secondaryTag = "P$dvProfile"
        risk = classifyDvProfileRisk(dvProfile)
    } else {
        val trimmed = videoRange?.trim().orEmpty()
        val plusIdx = trimmed.indexOf('+')
        secondaryTag = if (plusIdx >= 0) {
            trimmed.substring(plusIdx + 1).trim().takeIf { it.isNotEmpty() }
        } else null
        risk = DvProfileRisk.SAFE
    }

    val outerBg: Color
    val outerBorder: Color
    val chipBg: Color
    val chipText: Color
    when (risk) {
        DvProfileRisk.WARN -> {
            outerBg = Color(0xFF241D14).copy(alpha = 0.82f)
            outerBorder = CineArkWarning.copy(alpha = 0.48f)
            chipBg = CineArkWarning.copy(alpha = 0.24f)
            chipText = CineArkWarningSoft
        }
        DvProfileRisk.INFO -> {
            outerBg = Color(0xFF121A28).copy(alpha = 0.82f)
            outerBorder = CineArkInfo.copy(alpha = 0.42f)
            chipBg = CineArkInfo.copy(alpha = 0.22f)
            chipText = CineArkInfoSoft
        }
        else -> {
            outerBg = CineArkOnDark.copy(alpha = 0.14f)
            outerBorder = CineArkGlassBorderStrong
            chipBg = CineArkOnDark.copy(alpha = 0.16f)
            chipText = CineArkOnDark
        }
    }

    Row(
        modifier = Modifier
            .height(20.dp)
            .clip(DetailsInlineDvOuterShape)
            .background(outerBg)
            .border(0.7.dp, outerBorder, DetailsInlineDvOuterShape)
            .padding(start = 5.dp, end = if (secondaryTag != null) 2.dp else 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = "DV",
            fontSize = 11.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = CineArkOnDark,
            maxLines = 1,
            softWrap = false,
        )
        if (secondaryTag != null) {
            Box(
                modifier = Modifier
                    .clip(DetailsInlineDvInnerShape)
                    .background(chipBg)
                    .padding(horizontal = 4.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = secondaryTag,
                    fontSize = 10.5.sp,
                    lineHeight = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = chipText,
                    maxLines = 1,
                    softWrap = false,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
        }
    }
}

/** 活规格栏多片源切换芯片（紧凑间距、完整文案：分辨率 · 动态范围/DV微标 · 码率）。 */
@Composable
internal fun DetailsLiveVersionChip(
    spec: HeroLiveVersionSpec,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.04f else 1f,
        animationSpec = DetailsFocusScaleSpec,
        label = "tvLiveVerScale",
    )
    val textColor = if (focused) ArkFocusText else ArkTextPrimary
    val sepColor = textColor.copy(alpha = 0.72f)
    val textStyle = MaterialTheme.typography.labelMedium.copy(
        fontSize = 12.sp,
        lineHeight = 14.sp,
        fontFeatureSettings = "tnum",
    )
    val weight = if (focused) FontWeight.Bold else FontWeight.Medium

    Row(
        modifier = modifier
            .height(28.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(DetailsLiveChipShape)
            .background(if (focused) ArkFocusBg else CineArkGlassFill)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) CineArkGoldLight else DetailsLiveChipIdleBorder,
                shape = DetailsLiveChipShape,
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(start = 8.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.Layers,
            contentDescription = "选择片源",
            tint = if (focused) CineArkGoldLight else CineArkGoldLight.copy(alpha = 0.86f),
            modifier = Modifier
                .padding(end = 4.dp)
                .size(13.dp),
        )
        if (!spec.hasStructuredSpec) {
            Text(
                text = spec.fallbackName,
                style = textStyle,
                fontWeight = weight,
                color = textColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            val resolution = spec.resolution
            val dvProfile = spec.dvProfile
            val videoRange = spec.videoRange
            val bitrateText = spec.bitrateText
            val isDv = dvProfile != null || isDolbyVisionRange(videoRange)
            val plainRange = if (!isDv) formatDynamicRangeLabel(videoRange, null) else null
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                var hasPrev = false
                if (resolution != null) {
                    Text(
                        text = resolution,
                        style = textStyle,
                        fontWeight = weight,
                        color = textColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                    hasPrev = true
                }
                if (isDv) {
                    if (hasPrev) {
                        Text(text = "·", style = textStyle, color = sepColor, maxLines = 1, softWrap = false)
                    }
                    DetailsCompactDvSplitBadge(dvProfile = dvProfile, videoRange = videoRange)
                    hasPrev = true
                } else if (plainRange != null) {
                    if (hasPrev) {
                        Text(text = "·", style = textStyle, color = sepColor, maxLines = 1, softWrap = false)
                    }
                    Text(
                        text = plainRange,
                        style = textStyle,
                        fontWeight = weight,
                        color = textColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                    hasPrev = true
                }
                if (bitrateText != null) {
                    if (hasPrev) {
                        Text(text = "·", style = textStyle, color = sepColor, maxLines = 1, softWrap = false)
                    }
                    Text(
                        text = bitrateText,
                        style = textStyle,
                        fontWeight = weight,
                        color = textColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = null,
            tint = if (focused) CineArkGoldLight else CineArkGoldLight.copy(alpha = 0.78f),
            modifier = Modifier
                .padding(start = 2.dp)
                .size(14.dp),
        )
    }
}

/** 活规格栏多音轨切换芯片（与多片源芯片统一视觉与紧凑间距）。 */
@Composable
internal fun DetailsLiveAudioChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.04f else 1f,
        animationSpec = DetailsFocusScaleSpec,
        label = "tvLiveAudioScale",
    )
    Row(
        modifier = modifier
            .height(28.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(DetailsLiveChipShape)
            .background(if (focused) ArkFocusBg else CineArkGlassFill)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) CineArkGoldLight else DetailsLiveChipIdleBorder,
                shape = DetailsLiveChipShape,
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(start = 8.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Audiotrack,
            contentDescription = "选择音轨",
            tint = if (focused) CineArkGoldLight else CineArkGoldLight.copy(alpha = 0.86f),
            modifier = Modifier
                .padding(end = 4.dp)
                .size(13.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, lineHeight = 14.sp),
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) ArkFocusText else ArkTextPrimary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = null,
            tint = if (focused) CineArkGoldLight else CineArkGoldLight.copy(alpha = 0.78f),
            modifier = Modifier
                .padding(start = 2.dp)
                .size(14.dp),
        )
    }
}

/** 活规格栏尾部媒体信息矢量按钮（打开原有 DetailsMediaInfoOverlay）。 */
@Composable
internal fun DetailsMediaInfoIconChip(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = DetailsFocusScaleSpec,
        label = "tvMediaInfoIconScale",
    )
    Row(
        modifier = modifier
            .height(28.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(DetailsLiveChipShape)
            .background(if (focused) ArkFocusBg else DetailsGlassBg)
            .border(
                width = if (focused) 2.dp else 0.8.dp,
                color = if (focused) CineArkGoldLight else CineArkGlassBorder,
                shape = DetailsLiveChipShape,
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        DetailsSpecDetailIcon(
            tint = if (focused) CineArkGoldLight else ArkTextSecondary,
            modifier = Modifier.size(15.dp),
        )
        DetailsSpecChevronIcon(
            tint = if (focused) CineArkGoldLight else ArkTextSecondary,
            modifier = Modifier.size(13.dp),
        )
    }
}

/** 主按钮药丸（「焦点即点亮」）：未聚焦暖金玻璃，聚焦点亮高饱和琥珀金渐变 + 深黑粗字。 */
@Composable
internal fun DetailsPrimaryPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onFocusChanged: ((Boolean) -> Unit)? = null,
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
            .then(
                when {
                    !enabled -> Modifier
                        .background(CineArkSurfaceDisabled, DetailsPillShape)
                        .border(1.dp, CineArkGlassBorderStrong, DetailsPillShape)
                    focused -> Modifier
                        .background(CinemaGoldButtonBrush, DetailsPillShape)
                        .border(2.dp, CinemaPrimaryFocusBorder, DetailsPillShape)
                    else -> Modifier
                        .background(CinemaGlassWarmBrush, DetailsPillShape)
                        .border(1.dp, CinemaGlassWarmBorder, DetailsPillShape)
                },
            )
            .onFocusChanged {
                val now = it.isFocused || it.hasFocus
                focused = now
                onFocusChanged?.invoke(now)
            }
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
                focused -> ArkTextOnGold
                else -> CineArkGoldLight
            },
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            color = when {
                !enabled -> ArkTextSecondary
                focused -> ArkTextOnGold
                else -> CineArkGoldLight
            },
        )
    }
}

/** 毛玻璃圆形图标键（从头播放/收藏/标为已看/其它片源），聚焦时在正下方浮出轻提示，不撑宽操作行。 */
@Composable
internal fun DetailsIconButton(
    icon: ImageVector,
    contentDescription: String,
    activeTint: Color? = null,
    focusTooltip: String? = null,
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
        modifier = Modifier
            .size(46.dp)
            .zIndex(if (focused) 2f else 0f),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier
                .size(46.dp)
                .graphicsLayer {
                    val s = scaleState.value
                    scaleX = s
                    scaleY = s
                }
                .clip(CircleShape)
                .background(if (focused) ArkFocusBg else DetailsGlassBg)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) CineArkGoldLight else CineArkGlassBorder,
                    shape = CircleShape,
                )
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
                    activeTint != null -> activeTint
                    focused -> CineArkGoldLight
                    else -> Color.White
                },
                modifier = Modifier.size(21.dp),
            )
        }

        if (focused && !focusTooltip.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .offset(y = 28.dp)
                    .wrapContentSize(align = Alignment.TopCenter, unbounded = true)
                    .clip(DetailsFocusTooltipShape)
                    .background(CineArkGlassFillStrong)
                    .border(0.8.dp, CineArkGlassBorderStrong, DetailsFocusTooltipShape)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = focusTooltip,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 13.sp),
                    fontWeight = FontWeight.Medium,
                    color = ArkFocusText,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}
