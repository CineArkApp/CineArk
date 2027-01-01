package app.cineark.tv.core.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.model.DvProfileRisk
import app.cineark.tv.core.model.classifyDvProfileRisk
import app.cineark.tv.core.model.formatDynamicRangeLabel
import app.cineark.tv.core.model.normalizeDvProfile

/** 方案 A 杜比视界双段微标尺寸档位（严格对齐预览稿）。 */
enum class DvBadgeSize(
    val height: Dp,
    val outerCorner: Dp,
    val innerCorner: Dp,
    val startPad: Dp,
    val endPad: Dp,
    val fallbackPadH: Dp,
    val gap: Dp,
    val chipPadH: Dp,
    val chipPadV: Dp,
    val fontSize: TextUnit,
    val lineHeight: TextUnit,
) {
    DETAILS(
        height = 26.dp,
        outerCorner = 6.dp,
        innerCorner = 4.dp,
        startPad = 8.dp,
        endPad = 4.dp,
        fallbackPadH = 8.dp,
        gap = 4.dp,
        chipPadH = 5.dp,
        chipPadV = 2.dp,
        fontSize = 11.5.sp,
        lineHeight = 12.5.sp,
    ),
    TV_OSD(
        height = 22.dp,
        outerCorner = 5.dp,
        innerCorner = 4.dp,
        startPad = 7.dp,
        endPad = 3.dp,
        fallbackPadH = 7.dp,
        gap = 4.dp,
        chipPadH = 5.dp,
        chipPadV = 1.5.dp,
        fontSize = 11.sp,
        lineHeight = 12.sp,
    ),
    MOBILE_OSD(
        height = 24.dp,
        outerCorner = 5.dp,
        innerCorner = 4.dp,
        startPad = 7.dp,
        endPad = 3.dp,
        fallbackPadH = 7.dp,
        gap = 4.dp,
        chipPadH = 5.dp,
        chipPadV = 2.dp,
        fontSize = 11.5.sp,
        lineHeight = 12.5.sp,
    ),
}

private val DvWarnOuterBg = Color(0xFF241D14).copy(alpha = 0.78f)
private val DvWarnBorder = CineArkWarning.copy(alpha = 0.50f)
private val DvWarnChipBg = CineArkWarning.copy(alpha = 0.24f)
private val DvInfoOuterBg = Color(0xFF121A28).copy(alpha = 0.78f)
private val DvInfoBorder = CineArkInfo.copy(alpha = 0.45f)
private val DvInfoChipBg = CineArkInfo.copy(alpha = 0.22f)
private val DvSafeOuterBg = CineArkOnDark.copy(alpha = 0.16f)
private val DvSafeChipBg = CineArkOnDark.copy(alpha = 0.16f)

private val DvFallbackBg = CineArkWarning.copy(alpha = 0.16f)
private val DvFallbackBorder = CineArkWarning.copy(alpha = 0.55f)
private val DvP81ConvertedBg = CineArkInfo.copy(alpha = 0.16f)
private val DvP81ConvertedBorder = CineArkInfo.copy(alpha = 0.55f)

private val DvInlineWarnLightBg = Color(0xFFD97706).copy(alpha = 0.18f)
private val DvInlineWarnLightText = Color(0xFF92400E)
private val DvInlineWarnDarkBg = CineArkWarning.copy(alpha = 0.18f)
private val DvInlineWarnDarkBorder = CineArkWarning.copy(alpha = 0.45f)
private val DvInlineInfoLightBg = Color(0xFF2563EB).copy(alpha = 0.14f)
private val DvInlineInfoLightText = Color(0xFF1D4ED8)
private val DvInlineInfoDarkBg = CineArkInfo.copy(alpha = 0.16f)
private val DvInlineInfoDarkBorder = CineArkInfo.copy(alpha = 0.38f)
private val DvInlineSafeDarkBg = CineArkOnDark.copy(alpha = 0.12f)
private val DvInlineChipShape = RoundedCornerShape(4.dp)

/**
 * 方案 A 双段微标 `[ DV | P7.6 ]`，以及播放器降级态单胶囊 `[ DV P7.6 → HEVC ]`。
 */
@Composable
fun DolbyVisionSplitBadge(
    dvProfile: String?,
    size: DvBadgeSize,
    modifier: Modifier = Modifier,
    dvFallbackActive: Boolean = false,
    fallbackBaseCodec: String = "HEVC",
    convertedToP81: Boolean = false,
) {
    val normProfile = normalizeDvProfile(dvProfile)
    val outerShape = RoundedCornerShape(size.outerCorner)
    if (convertedToP81 || dvFallbackActive) {
        val bg = if (convertedToP81) DvP81ConvertedBg else DvFallbackBg
        val border = if (convertedToP81) DvP81ConvertedBorder else DvFallbackBorder
        val sourceColor = if (convertedToP81) CineArkInfoSoft else CineArkWarningSoft
        val targetLabel = if (convertedToP81) "P8.1" else fallbackBaseCodec
        Row(
            modifier = modifier
                .height(size.height)
                .clip(outerShape)
                .background(bg)
                .border(0.8.dp, border, outerShape)
                .padding(horizontal = size.fallbackPadH),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = if (normProfile != null) "DV P$normProfile" else "DV",
                fontSize = size.fontSize,
                lineHeight = size.lineHeight,
                fontWeight = FontWeight.SemiBold,
                color = sourceColor,
                maxLines = 1,
                softWrap = false,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
            Text(
                text = "→",
                fontSize = size.fontSize,
                lineHeight = size.lineHeight,
                fontWeight = FontWeight.SemiBold,
                color = sourceColor.copy(alpha = 0.70f),
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = targetLabel,
                fontSize = size.fontSize,
                lineHeight = size.lineHeight,
                fontWeight = FontWeight.SemiBold,
                color = CineArkOnDark,
                maxLines = 1,
                softWrap = false,
            )
        }
        return
    }

    val risk = classifyDvProfileRisk(normProfile)
    val outerBg: Color
    val outerBorder: Color
    val chipBg: Color
    val chipText: Color
    when (risk) {
        DvProfileRisk.WARN -> {
            outerBg = DvWarnOuterBg
            outerBorder = DvWarnBorder
            chipBg = DvWarnChipBg
            chipText = CineArkWarningSoft
        }
        DvProfileRisk.INFO -> {
            outerBg = DvInfoOuterBg
            outerBorder = DvInfoBorder
            chipBg = DvInfoChipBg
            chipText = CineArkInfoSoft
        }
        else -> {
            outerBg = DvSafeOuterBg
            outerBorder = CineArkGlassBorderStrong
            chipBg = DvSafeChipBg
            chipText = CineArkOnDark
        }
    }

    val innerShape = RoundedCornerShape(size.innerCorner)
    Row(
        modifier = modifier
            .height(size.height)
            .clip(outerShape)
            .background(outerBg)
            .border(0.8.dp, outerBorder, outerShape)
            .padding(
                start = size.startPad,
                end = if (normProfile != null) size.endPad else size.startPad,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(size.gap),
    ) {
        Text(
            text = "DV",
            fontSize = size.fontSize,
            lineHeight = size.lineHeight,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.3.sp,
            color = CineArkOnDark,
            maxLines = 1,
            softWrap = false,
        )
        if (normProfile != null) {
            Box(
                modifier = Modifier
                    .clip(innerShape)
                    .background(chipBg)
                    .padding(horizontal = size.chipPadH, vertical = size.chipPadV),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "P$normProfile",
                    fontSize = size.fontSize,
                    lineHeight = size.lineHeight,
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

/**
 * 尚未探测出具体 Profile 时的杜比视界动态范围双段微标（中性玻璃色，如 `[ DV | HDR10 ]` / `[ DV | HLG ]` / `[ DV ]`）。
 */
@Composable
fun DolbyVisionRangeBadge(
    videoRange: String,
    size: DvBadgeSize,
    modifier: Modifier = Modifier,
) {
    val trimmed = videoRange.trim()
    val plusIdx = trimmed.indexOf('+')
    val secondaryTag = if (plusIdx >= 0) {
        trimmed.substring(plusIdx + 1).trim().takeIf { it.isNotEmpty() }
    } else null
    val outerShape = RoundedCornerShape(size.outerCorner)
    val innerShape = RoundedCornerShape(size.innerCorner)
    Row(
        modifier = modifier
            .height(size.height)
            .clip(outerShape)
            .background(DvSafeOuterBg)
            .border(0.8.dp, CineArkGlassBorderStrong, outerShape)
            .padding(
                start = size.startPad,
                end = if (secondaryTag != null) size.endPad else size.startPad,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(size.gap),
    ) {
        Text(
            text = "DV",
            fontSize = size.fontSize,
            lineHeight = size.lineHeight,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.3.sp,
            color = CineArkOnDark,
            maxLines = 1,
            softWrap = false,
        )
        if (secondaryTag != null) {
            Box(
                modifier = Modifier
                    .clip(innerShape)
                    .background(DvSafeChipBg)
                    .padding(horizontal = size.chipPadH, vertical = size.chipPadV),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = secondaryTag,
                    fontSize = size.fontSize,
                    lineHeight = size.lineHeight,
                    fontWeight = FontWeight.Bold,
                    color = CineArkOnDark,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/** 版本列表行内嵌杜比视界 Profile 微标（自动适配暗底静息态与浅底高亮态）。 */
@Composable
fun DvInlineMicroChip(
    label: String,
    risk: DvProfileRisk,
    onLightSurface: Boolean,
    fontSize: TextUnit = 11.sp,
    modifier: Modifier = Modifier,
) {
    if (risk == DvProfileRisk.SAFE && onLightSurface) {
        Text(
            text = label,
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
            color = ArkTextOnGold,
            maxLines = 1,
            softWrap = false,
            style = TextStyle(fontFeatureSettings = "tnum"),
            modifier = modifier,
        )
        return
    }
    val bg: Color
    val border: Color?
    val textColor: Color
    val weight: FontWeight
    when (risk) {
        DvProfileRisk.WARN -> if (onLightSurface) {
            bg = DvInlineWarnLightBg
            border = null
            textColor = DvInlineWarnLightText
            weight = FontWeight.Bold
        } else {
            bg = DvInlineWarnDarkBg
            border = DvInlineWarnDarkBorder
            textColor = CineArkWarningSoft
            weight = FontWeight.Bold
        }
        DvProfileRisk.INFO -> if (onLightSurface) {
            bg = DvInlineInfoLightBg
            border = null
            textColor = DvInlineInfoLightText
            weight = FontWeight.Bold
        } else {
            bg = DvInlineInfoDarkBg
            border = DvInlineInfoDarkBorder
            textColor = CineArkInfoSoft
            weight = FontWeight.SemiBold
        }
        else -> {
            bg = DvInlineSafeDarkBg
            border = null
            textColor = CineArkOnDark
            weight = FontWeight.SemiBold
        }
    }
    Box(
        modifier = modifier
            .clip(DvInlineChipShape)
            .background(bg)
            .then(
                if (border != null) Modifier.border(0.8.dp, border, DvInlineChipShape) else Modifier,
            )
            .padding(horizontal = 5.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = fontSize,
            lineHeight = fontSize * 1.15f,
            fontWeight = weight,
            color = textColor,
            maxLines = 1,
            softWrap = false,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
    }
}

/** 单行规格文案，居中嵌入方案 A 的 DV Profile 微标。 */
@Composable
fun DynamicRangeSpecRow(
    leadingText: String?,
    videoRange: String?,
    dvProfile: String?,
    trailingText: String?,
    textStyle: TextStyle,
    fontWeight: FontWeight = FontWeight.Medium,
    textColor: Color,
    onLightSurface: Boolean = false,
    fallbackText: String? = null,
    chipFontSize: TextUnit = textStyle.fontSize,
    modifier: Modifier = Modifier,
) {
    val leading = leadingText?.trim()?.takeIf { it.isNotEmpty() }
    val normProfile = normalizeDvProfile(dvProfile)
    val rangeLabel = formatDynamicRangeLabel(videoRange, normProfile)
    val trailing = trailingText?.trim()?.takeIf { it.isNotEmpty() }
    val sepColor = textColor.copy(alpha = 0.45f)

    if (leading == null && rangeLabel == null && trailing == null) {
        val fallback = fallbackText?.trim()?.takeIf { it.isNotEmpty() } ?: return
        Text(
            text = fallback,
            style = textStyle,
            fontWeight = fontWeight,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier,
        )
        return
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        var hasPrev = false
        if (leading != null) {
            Text(
                text = leading,
                style = textStyle,
                fontWeight = fontWeight,
                color = textColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = if (leading.length > 12) Modifier.weight(1f, fill = false) else Modifier,
            )
            hasPrev = true
        }
        if (rangeLabel != null) {
            if (hasPrev) {
                Text(
                    text = "·",
                    style = textStyle,
                    fontWeight = fontWeight,
                    color = sepColor,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (normProfile != null) {
                DvInlineMicroChip(
                    label = rangeLabel,
                    risk = classifyDvProfileRisk(normProfile),
                    onLightSurface = onLightSurface,
                    fontSize = chipFontSize,
                )
            } else {
                Text(
                    text = rangeLabel,
                    style = textStyle,
                    fontWeight = fontWeight,
                    color = textColor,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            hasPrev = true
        }
        if (trailing != null) {
            if (hasPrev) {
                Text(
                    text = "·",
                    style = textStyle,
                    fontWeight = fontWeight,
                    color = sepColor,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Text(
                text = trailing,
                style = textStyle,
                fontWeight = fontWeight,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}
