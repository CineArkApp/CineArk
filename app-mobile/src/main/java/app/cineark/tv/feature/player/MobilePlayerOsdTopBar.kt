package app.cineark.tv.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.model.isDolbyVisionRange
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.DolbyVisionRangeBadge
import app.cineark.tv.core.ui.theme.DolbyVisionSplitBadge
import app.cineark.tv.core.ui.theme.DvBadgeSize
import app.cineark.tv.feature.player.dv.ActiveDvOutputPath

@Composable
internal fun MobilePlayerOsdTopBar(
    title: String,
    isLandscape: Boolean,
    outerHPad: Dp,
    resBadge: String?,
    dvPath: ActiveDvOutputPath,
    effectiveDvProfile: String?,
    effectiveVideoRange: String?,
    showDvFallback: Boolean,
    videoBaseCodec: String?,
    hasAnyTopBadge: Boolean,
    metaLine: String,
    showInfoHud: Boolean,
    onExitPlayer: () -> Unit,
    onToggleInfoHud: () -> Unit,
    onLockScreen: () -> Unit,
    onOpenMore: () -> Unit,
    onUserInteraction: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenItemDetails: (() -> Unit)? = null,
) {
    val mobileBridge = LocalMobilePlayerBridge.current
    val topVisualDp = if (isLandscape) 40 else 38
    val topTouchDp = 44
    val topIconDp = 20
    val metaBadgesRow: @Composable () -> Unit = {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            resBadge?.let { MobileTopBadgeChip(it, isLandscape) }
            when {
                dvPath == ActiveDvOutputPath.CONVERTED_P81 -> DolbyVisionSplitBadge(
                    dvProfile = effectiveDvProfile, size = DvBadgeSize.MOBILE_OSD, convertedToP81 = true,
                )
                dvPath == ActiveDvOutputPath.CONVERTED_HDR10 -> DolbyVisionSplitBadge(
                    dvProfile = effectiveDvProfile, size = DvBadgeSize.MOBILE_OSD,
                    dvFallbackActive = true, fallbackBaseCodec = "HDR10",
                )
                showDvFallback || dvPath == ActiveDvOutputPath.FALLBACK_HDR10 || effectiveDvProfile != null -> DolbyVisionSplitBadge(
                    dvProfile = effectiveDvProfile, size = DvBadgeSize.MOBILE_OSD,
                    dvFallbackActive = showDvFallback || dvPath == ActiveDvOutputPath.FALLBACK_HDR10,
                    fallbackBaseCodec = videoBaseCodec ?: "HEVC",
                )
                isDolbyVisionRange(effectiveVideoRange) -> DolbyVisionRangeBadge(
                    videoRange = effectiveVideoRange.orEmpty(),
                    size = DvBadgeSize.MOBILE_OSD,
                )
                else -> effectiveVideoRange?.takeIf { it.isNotBlank() }?.let { MobileTopBadgeChip(it, isLandscape) }
            }
            if (metaLine.isNotBlank()) {
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp,
                    ),
                    color = Color.White.copy(alpha = 0.88f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(MobileTopScrimBrush)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .padding(horizontal = outerHPad)
            .padding(top = if (isLandscape) 12.dp else 10.dp, bottom = 24.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(if (isLandscape) 0.dp else 2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 12.dp else 10.dp),
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 10.dp else 8.dp),
                ) {
                    MobileTopOrbButton(
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "退出播放",
                        visualSizeDp = topVisualDp,
                        touchSizeDp = topTouchDp,
                        iconSizeDp = topIconDp,
                        onClick = onExitPlayer,
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = if (onOpenItemDetails != null) {
                                Modifier
                                    .clip(MobileBadgeShape)
                                    .arkInteractive(onClick = onOpenItemDetails)
                            } else Modifier,
                        ) {
                            Text(
                                text = title.ifBlank { "正在播放" },
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 16.5.sp,
                                    lineHeight = 22.sp,
                                ),
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (onOpenItemDetails != null) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = "影片详情",
                                    tint = Color.White.copy(alpha = 0.82f),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        if (isLandscape && (hasAnyTopBadge || metaLine.isNotBlank())) {
                            metaBadgesRow()
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 6.dp else 4.dp),
                ) {
                    if (mobileBridge.isPipSupported) {
                        MobileTopOrbButton(
                            icon = Icons.Rounded.PictureInPictureAlt,
                            contentDescription = "小窗画中画",
                            visualSizeDp = topVisualDp, touchSizeDp = topTouchDp, iconSizeDp = topIconDp,
                            onClick = { mobileBridge.enterPip() },
                        )
                    }
                    if (isLandscape) {
                        MobileTopOrbButton(
                            icon = Icons.Outlined.Info,
                            contentDescription = "播放信息与详情",
                            active = showInfoHud,
                            visualSizeDp = topVisualDp, touchSizeDp = topTouchDp, iconSizeDp = topIconDp,
                            onClick = { onToggleInfoHud(); onUserInteraction() },
                        )
                    }
                    MobileTopOrbButton(
                        icon = Icons.Rounded.LockOpen,
                        contentDescription = "锁定屏幕",
                        visualSizeDp = topVisualDp, touchSizeDp = topTouchDp, iconSizeDp = topIconDp,
                        onClick = onLockScreen,
                    )
                    MobileTopOrbButton(
                        icon = Icons.Rounded.MoreHoriz,
                        contentDescription = "更多选项与详情",
                        visualSizeDp = topVisualDp, touchSizeDp = topTouchDp,
                        iconSizeDp = topIconDp,
                        onClick = onOpenMore,
                    )
                }
            }
            if (!isLandscape && (hasAnyTopBadge || metaLine.isNotBlank())) {
                Box(modifier = Modifier.padding(start = 48.dp, end = 8.dp)) {
                    metaBadgesRow()
                }
            }
        }
    }
}

@Composable
private fun MobileTopBadgeChip(text: String, isLandscape: Boolean) {
    Box(
        Modifier
            .height(24.dp)
            .clip(MobileBadgeShape)
            .background(Color.White.copy(alpha = 0.18f))
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 12.sp,
                lineHeight = 14.sp,
            ),
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 1,
        )
    }
}
