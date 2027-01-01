package app.cineark.tv.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkTextOnGold
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkFocusSurfaceStrong
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkSurfaceElevated

internal val MobilePillShape = RoundedCornerShape(percent = 50)
internal val MobileTopCapsuleShape = RoundedCornerShape(26.dp)
internal val MobileConsoleShapeCompact = RoundedCornerShape(18.dp)
internal val MobileConsoleShapeLand = RoundedCornerShape(24.dp)
internal val MobileConsoleShapePort = RoundedCornerShape(22.dp)
internal val MobileHudShape = RoundedCornerShape(18.dp)
internal val MobileBadgeShape = RoundedCornerShape(5.dp)
internal val MobileTrackShape = RoundedCornerShape(99.dp)
internal val MobileSheetSideShape = RoundedCornerShape(topStart = 22.dp, bottomStart = 22.dp)
internal val MobileSheetBottomShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
internal val MobileSheetRowShape = RoundedCornerShape(12.dp)
internal val MobileSheetTabBarShape = RoundedCornerShape(12.dp)
internal val MobileSheetTabShape = RoundedCornerShape(9.dp)
internal val MobileConsoleGlassBrushV2 = Brush.verticalGradient(
    listOf(
        app.cineark.tv.core.ui.theme.CineArkPalette.MobilePlayerChrome.ConsoleGlassV2Top,
        app.cineark.tv.core.ui.theme.CineArkPalette.MobilePlayerChrome.ConsoleGlassV2Bottom,
    ),
)
internal val MobileConsoleRimV2 = Color.White.copy(alpha = 0.08f)
internal val MobileTopOrbBg = app.cineark.tv.core.ui.theme.CineArkPalette.MobilePlayerChrome.TopOrbV2Bg
internal val MobileTopOrbBorder = Color.White.copy(alpha = 0.14f)
internal val MobilePillV2Bg = Color.White.copy(alpha = 0.11f)
internal val MobilePillV2Border = Color.White.copy(alpha = 0.10f)
internal val MobilePillV2OffBg = Color.White.copy(alpha = 0.06f)
internal val MobilePillV2OffBorder = Color.Transparent
internal val MobilePillV2OffContent = Color.White.copy(alpha = 0.68f)
internal val MobilePlayOrbPlayingBg = Color.White.copy(alpha = 0.16f)
internal val MobilePlayOrbPlayingBorder = Color.White.copy(alpha = 0.18f)
internal val MobileDmFontSteps = listOf("小", "标准", "大")
internal val MobileDmSpeedSteps = listOf("0.75×", "1×", "1.25×", "1.5×")
internal val MobileDmAreaSteps = listOf("1/4 屏", "半屏", "3/4 屏", "全屏")
internal val MobileDmDensitySteps = listOf("清爽", "标准", "不限")
internal val MobileSubSizeSteps = listOf("小", "标准", "大", "特大")
internal val MobileSubPosSteps = listOf("底部", "标准", "偏高")
internal val MobileSubColorSteps = listOf("白色", "黄色", "浅灰")

internal val MobileTopScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to app.cineark.tv.core.ui.theme.CineArkPalette.MobilePlayerChrome.TopScrimStrong,
        0.58f to app.cineark.tv.core.ui.theme.CineArkPalette.MobilePlayerChrome.TopScrimMid,
        0.86f to app.cineark.tv.core.ui.theme.CineArkPalette.MobilePlayerChrome.TopScrimSoft,
        1.0f to Color.Transparent,
    ),
)
internal val MobileBottomScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to Color.Transparent,
        0.30f to app.cineark.tv.core.ui.theme.CineArkPalette.MobilePlayerChrome.OsdScrimSoft,
        0.72f to app.cineark.tv.core.ui.theme.CineArkPalette.MobilePlayerChrome.OsdScrimMidHigh,
        1.0f to app.cineark.tv.core.ui.theme.CineArkPalette.MobilePlayerChrome.OsdScrimStrong,
    ),
)
internal val MobileCapsuleGlassBrush = Brush.verticalGradient(
    listOf(
        app.cineark.tv.core.ui.theme.CineArkPalette.MobilePlayerChrome.CapsuleGlassTop,
        app.cineark.tv.core.ui.theme.CineArkPalette.MobilePlayerChrome.CapsuleGlassBottom,
    ),
)
internal val MobileConsoleGlassBrush = Brush.verticalGradient(
    listOf(
        app.cineark.tv.core.ui.theme.CineArkPalette.MobilePlayerChrome.ConsoleGlassTop,
        app.cineark.tv.core.ui.theme.CineArkPalette.MobilePlayerChrome.ConsoleGlassBottom,
    ),
)
internal val MobileCapsuleBorderBrush = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.25f), Color.White.copy(alpha = 0.10f)),
)
internal val MobileProgressFillBrush = Brush.horizontalGradient(
    listOf(CineArkPrimary, CineArkGoldLight),
)
internal val MobilePlayGoldBrush = Brush.linearGradient(
    listOf(CineArkGoldLight, CineArkPrimary),
)
internal val MobileSheetGlassBrush = Brush.verticalGradient(
    listOf(
        app.cineark.tv.core.ui.theme.CineArkPalette.MobilePlayerChrome.SheetGlassTop,
        app.cineark.tv.core.ui.theme.CineArkPalette.MobilePlayerChrome.SheetGlassBottom,
    ),
)


internal data class MobileOsdFeature(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val offState: Boolean = false,
    val speedHint: Boolean = false,
    val onClick: () -> Unit,
)

/** 方案 A 顶栏亮石板磨砂圆钮（视觉 36/34dp，外层保留 40/38dp 触控热区）。 */
@Composable
internal fun MobileTopOrbButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean = false,
    visualSizeDp: Int = 36,
    touchSizeDp: Int = 40,
    iconSizeDp: Int = 17,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(touchSizeDp.dp)
            .arkInteractive(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(visualSizeDp.dp)
                .clip(CircleShape)
                .background(if (active) CineArkPrimary.copy(alpha = 0.26f) else MobileTopOrbBg)
                .border(
                    width = 0.75.dp,
                    color = if (active) ArkAccentGold.copy(alpha = 0.62f) else MobileTopOrbBorder,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (active) CineArkGoldLight else Color.White,
                modifier = Modifier.size(iconSizeDp.dp),
            )
        }
    }
}

/** 方案 A 主播放/暂停圆钮：视觉 42dp，外层 48dp 触控热区；暂停呈琥珀金高亮，播放呈提亮磨砂圆钮。 */
@Composable
internal fun MobilePlayPauseOrb(
    isPlaying: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .arkInteractive(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .then(
                    if (isPlaying) {
                        Modifier
                            .background(MobilePlayOrbPlayingBg)
                            .border(1.dp, MobilePlayOrbPlayingBorder, CircleShape)
                    } else {
                        Modifier
                            .background(MobilePlayGoldBrush)
                            .border(1.dp, CineArkGoldLight, CircleShape)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "暂停" else "播放",
                tint = if (isPlaying) Color.White else ArkTextOnGold,
                modifier = Modifier.size(23.dp),
            )
        }
    }
}

@Composable
internal fun MobileChromeIcon(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = Color.White,
    active: Boolean = false,
    subtleGlass: Boolean = false,
    visualSizeDp: Int = 32,
    touchSizeDp: Int = 40,
    iconSizeDp: Int = 17,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(touchSizeDp.dp)
            .arkInteractive(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(visualSizeDp.dp)
                .clip(CircleShape)
                .then(
                    when {
                        active -> Modifier
                            .background(CineArkPrimary.copy(alpha = 0.26f))
                        subtleGlass -> Modifier
                            .background(Color.White.copy(alpha = 0.08f))
                        else -> Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(iconSizeDp.dp),
            )
        }
    }
}

/** 方案 A 紧凑提亮功能胶囊：视觉 38dp 高、外层 42dp 触控热区，完整保留前置矢量图标。 */
@Composable
internal fun MobileCompactActionPill(
    feature: MobileOsdFeature,
    modifier: Modifier = Modifier,
    minWidthDp: Int = 64,
    maxWidthDp: Int? = null,
) {
    val contentTint = when {
        feature.speedHint -> CineArkGoldLight
        feature.offState -> MobilePillV2OffContent
        else -> Color.White
    }
    Box(
        modifier = modifier
            .height(42.dp)
            .then(
                if (maxWidthDp != null) {
                    Modifier.widthIn(min = minWidthDp.dp, max = maxWidthDp.dp)
                } else {
                    Modifier.widthIn(min = minWidthDp.dp)
                },
            )
            .arkInteractive(onClick = feature.onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .clip(MobilePillShape)
                .background(if (feature.offState) MobilePillV2OffBg else MobilePillV2Bg)
                .padding(horizontal = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        ) {
            Icon(
                imageVector = feature.icon,
                contentDescription = null,
                tint = contentTint,
                modifier = Modifier.size(17.dp),
            )
            Text(
                text = feature.label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 13.5.sp,
                    fontFeatureSettings = "tnum",
                ),
                fontWeight = if (feature.speedHint) FontWeight.SemiBold else FontWeight.Medium,
                color = contentTint,
                maxLines = 1,
            )
        }
    }
}

/** 竖屏无框清爽动作条单元（去重框拥挤感，图标与文字舒展对齐）。 */
@Composable
internal fun MobileCompactPortraitCell(
    feature: MobileOsdFeature,
    modifier: Modifier = Modifier,
) {
    val contentTint = when {
        feature.speedHint -> CineArkGoldLight
        feature.offState -> MobilePillV2OffContent
        else -> Color.White.copy(alpha = 0.94f)
    }
    Box(
        modifier = modifier
            .height(50.dp)
            .widthIn(min = 52.dp)
            .clip(RoundedCornerShape(10.dp))
            .arkInteractive(onClick = feature.onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
        ) {
            Icon(
                imageVector = feature.icon,
                contentDescription = null,
                tint = contentTint,
                modifier = Modifier.size(21.dp),
            )
            Text(
                text = feature.label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 12.5.sp,
                    lineHeight = 15.sp,
                    fontFeatureSettings = "tnum",
                ),
                fontWeight = if (feature.speedHint) FontWeight.SemiBold else FontWeight.Medium,
                color = contentTint,
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun MobileSheetSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
        fontWeight = FontWeight.SemiBold,
        color = ArkTextSecondary,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 1.dp),
    )
}

@Composable
internal fun MobileSheetOptionRow(
    title: String,
    subtitle: String? = null,
    badges: List<String> = emptyList(),
    selected: Boolean,
    subtitleContent: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val profile = LocalArkUiProfile.current
    val compactLandscape = profile.isMobileLayout && profile.isLandscape
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (compactLandscape) 42.dp else 48.dp)
            .clip(MobileSheetRowShape)
            .background(if (selected) CineArkPrimary.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.055f))
            .then(
                if (selected) {
                    Modifier.border(1.dp, ArkAccentGold.copy(alpha = 0.55f), MobileSheetRowShape)
                } else Modifier,
            )
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = if (compactLandscape) 7.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                badges.forEach { b ->
                    Box(
                        modifier = Modifier
                            .clip(MobileBadgeShape)
                            .background(CineArkGlassHighlight)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(b, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = CineArkGoldLight, maxLines = 1)
                    }
                }
            }
            if (subtitleContent != null) {
                subtitleContent()
            } else if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                    color = ArkTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "已选中",
                tint = ArkAccentGold,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
internal fun MobileSheetActionRow(
    title: String,
    icon: ImageVector? = null,
    trailingText: String? = null,
    accent: Color = Color.White,
    iconTint: Color = Color.White.copy(alpha = 0.84f),
    showChevron: Boolean = false,
    onClick: () -> Unit,
) {
    val profile = LocalArkUiProfile.current
    val compactLandscape = profile.isMobileLayout && profile.isLandscape
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (compactLandscape) 42.dp else 48.dp)
            .clip(MobileSheetRowShape)
            .background(Color.White.copy(alpha = 0.055f))
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = if (compactLandscape) 7.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(19.dp),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.5.sp),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!trailingText.isNullOrBlank()) {
            Text(
                text = trailingText,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                color = if (accent == Color.White) ArkTextSecondary else accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 152.dp),
            )
        }
        if (showChevron) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = ArkTextSecondary,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

@Composable
internal fun MobileSheetToggleRow(
    title: String,
    checked: Boolean,
    icon: ImageVector? = null,
    subtitle: String? = null,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .clip(MobileSheetRowShape)
            .background(Color.White.copy(alpha = 0.055f))
            .arkInteractive(onClick = onToggle)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (checked) CineArkGoldLight else Color.White.copy(alpha = 0.84f),
                modifier = Modifier.size(19.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.5.sp),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = ArkTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier.scale(0.80f),
            colors = SwitchDefaults.colors(
                checkedThumbColor = ArkTextOnGold,
                checkedTrackColor = ArkAccentGold,
                uncheckedThumbColor = Color.White.copy(alpha = 0.78f),
                uncheckedTrackColor = Color.White.copy(alpha = 0.14f),
                uncheckedBorderColor = Color.White.copy(alpha = 0.22f),
            ),
        )
    }
}

@Composable
internal fun MobileSheetSegmentedRow(
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MobileSheetRowShape)
            .background(Color.White.copy(alpha = 0.05f))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { opt ->
            val active = opt == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(MobileSheetTabShape)
                    .background(if (active) CineArkPrimary.copy(alpha = 0.24f) else Color.Transparent)
                    .then(
                        if (active) Modifier.border(1.dp, ArkAccentGold.copy(alpha = 0.62f), MobileSheetTabShape)
                        else Modifier,
                    )
                    .arkInteractive(onClick = { onSelect(opt) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = opt,
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active) CineArkGoldLight else CineArkOnDark.copy(alpha = 0.78f),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun MobileDanmakuOffsetRow(
    offsetMs: Long,
    onAdjust: (Long) -> Unit,
    onReset: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MobileSheetRowShape)
            .background(Color.White.copy(alpha = 0.055f))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "时间偏移",
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                fontWeight = FontWeight.Medium,
                color = CineArkOnDark.copy(alpha = 0.88f),
            )
            Text(
                text = formatDanmakuOffsetLabel(offsetMs),
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                fontWeight = FontWeight.SemiBold,
                color = if (offsetMs == 0L) ArkTextSecondary else CineArkGoldLight,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val steps = listOf(
                "-5s" to { onAdjust(-DANMAKU_OFFSET_COARSE_STEP_MS) },
                "-0.5s" to { onAdjust(-DANMAKU_OFFSET_FINE_STEP_MS) },
                "归零" to onReset,
                "+0.5s" to { onAdjust(+DANMAKU_OFFSET_FINE_STEP_MS) },
                "+5s" to { onAdjust(+DANMAKU_OFFSET_COARSE_STEP_MS) },
            )
            steps.forEach { (label, action) ->
                val isResetActive = label == "归零" && offsetMs != 0L
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(MobileSheetTabShape)
                        .background(if (isResetActive) CineArkFocusSurfaceStrong else Color.White.copy(alpha = 0.08f))
                        .then(
                            if (isResetActive) Modifier.border(1.dp, CineArkGoldLight.copy(alpha = 0.65f), MobileSheetTabShape)
                            else Modifier,
                        )
                        .arkInteractive(onClick = action),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = if (isResetActive) FontWeight.Bold else FontWeight.Medium,
                        color = if (isResetActive) CineArkGoldLight else Color.White,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
internal fun MobileSubtitleOffsetRow(
    offsetMs: Long,
    onAdjust: (Long) -> Unit,
    onReset: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MobileSheetRowShape)
            .background(Color.White.copy(alpha = 0.055f))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "字幕偏移",
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                fontWeight = FontWeight.Medium,
                color = CineArkOnDark.copy(alpha = 0.88f),
            )
            Text(
                text = formatSubtitleOffsetLabel(offsetMs),
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                fontWeight = FontWeight.SemiBold,
                color = if (offsetMs == 0L) ArkTextSecondary else CineArkGoldLight,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val steps = listOf(
                "-0.5s" to { onAdjust(-SUBTITLE_OFFSET_COARSE_STEP_MS) },
                "-0.1s" to { onAdjust(-SUBTITLE_OFFSET_MICRO_STEP_MS) },
                "归零" to onReset,
                "+0.1s" to { onAdjust(+SUBTITLE_OFFSET_MICRO_STEP_MS) },
                "+0.5s" to { onAdjust(+SUBTITLE_OFFSET_COARSE_STEP_MS) },
            )
            steps.forEach { (label, action) ->
                val isResetActive = label == "归零" && offsetMs != 0L
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(MobileSheetTabShape)
                        .background(if (isResetActive) CineArkFocusSurfaceStrong else Color.White.copy(alpha = 0.08f))
                        .then(
                            if (isResetActive) Modifier.border(1.dp, CineArkGoldLight.copy(alpha = 0.65f), MobileSheetTabShape)
                            else Modifier,
                        )
                        .arkInteractive(onClick = action),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = if (isResetActive) FontWeight.Bold else FontWeight.Medium,
                        color = if (isResetActive) CineArkGoldLight else Color.White,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
internal fun MobileSheetBackRow(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(MobileSheetRowShape)
            .background(Color.White.copy(alpha = 0.07f))
            .border(1.dp, CineArkGlassBorder, MobileSheetRowShape)
            .arkInteractive(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "返回",
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.5.sp),
            fontWeight = FontWeight.SemiBold,
            color = CineArkGoldLight,
        )
    }
}
