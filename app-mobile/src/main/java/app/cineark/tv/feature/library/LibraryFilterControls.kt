package app.cineark.tv.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkMediaCard
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkControlHover
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkTextSubtle
import app.cineark.tv.core.ui.theme.CinemaAccentPurple
import app.cineark.tv.core.ui.theme.CinemaAccentPurpleSoft
import app.cineark.tv.core.ui.theme.CinemaGlassWarmBorder
import app.cineark.tv.core.ui.theme.CinemaGlassWarmBrush
import app.cineark.tv.core.ui.theme.CinemaGoldButtonBrush
import app.cineark.tv.core.ui.theme.CinemaIconBadge
import app.cineark.tv.feature.server.LibraryItem

private val LibCardItemShape = RoundedCornerShape(13.dp)
internal val LibChipShape = RoundedCornerShape(11.dp)
private val LibActiveBarShape = RoundedCornerShape(2.dp)

@Composable
internal fun LibraryPanelSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, letterSpacing = 0.5.sp),
        fontWeight = FontWeight.SemiBold,
        color = CineArkTextSubtle,
        modifier = Modifier.padding(start = 2.dp, bottom = 2.dp),
    )
}

@Composable
internal fun LibrarySummaryJumpCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    iconTint: Color,
    accentColor: Color,
    warm: Boolean,
    subtitleHighlighted: Boolean,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(LibCardItemShape)
            .then(
                if (warm) {
                    Modifier
                        .background(CinemaGlassWarmBrush, LibCardItemShape)
                        .border(1.dp, CinemaGlassWarmBorder, LibCardItemShape)
                } else {
                    Modifier
                        .background(Color.White.copy(alpha = 0.06f), LibCardItemShape)
                        .border(1.dp, CineArkGlassBorder, LibCardItemShape)
                },
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CinemaIconBadge(
            icon = icon,
            tint = iconTint,
            containerColor = accentColor.copy(alpha = 0.16f),
            borderColor = accentColor.copy(alpha = 0.36f),
            size = 34.dp,
            iconSize = 17.dp,
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = ArkTextPrimary,
                maxLines = 1,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                color = if (subtitleHighlighted) CineArkGoldLight else ArkTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = CineArkTextSubtle,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
internal fun LibraryDirectionCard(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .height(42.dp)
            .clip(LibChipShape)
            .then(
                if (selected) {
                    Modifier
                        .background(CinemaGlassWarmBrush, LibChipShape)
                        .border(1.dp, CinemaGlassWarmBorder, LibChipShape)
                } else {
                    Modifier
                        .background(Color.White.copy(alpha = 0.06f), LibChipShape)
                        .border(1.dp, CineArkGlassBorder, LibChipShape)
                },
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) CineArkGoldLight else ArkTextSecondary,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) CineArkGoldLight else ArkTextSecondary,
            maxLines = 1,
        )
    }
}

@Composable
internal fun LibrarySortOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(LibCardItemShape)
            .then(
                if (selected) {
                    Modifier
                        .background(CinemaGlassWarmBrush, LibCardItemShape)
                        .border(1.dp, CinemaGlassWarmBorder, LibCardItemShape)
                } else {
                    Modifier
                        .background(Color.White.copy(alpha = 0.05f), LibCardItemShape)
                        .border(1.dp, CineArkGlassBorder, LibCardItemShape)
                },
            )
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(16.dp)
                .clip(LibActiveBarShape)
                .background(if (selected) CineArkGoldLight else Color.Transparent),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) CineArkGoldLight else ArkTextPrimary,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = "已选中",
                tint = CineArkGoldLight,
                modifier = Modifier.size(18.dp),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .border(1.5.dp, Color.White.copy(alpha = 0.24f), CircleShape),
            )
        }
    }
}

@Composable
internal fun LibraryStatusChipCard(
    label: String,
    selected: Boolean,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .height(44.dp)
            .clip(LibChipShape)
            .then(
                if (selected) {
                    Modifier
                        .background(CinemaGlassWarmBrush, LibChipShape)
                        .border(1.dp, CinemaGlassWarmBorder, LibChipShape)
                } else {
                    Modifier
                        .background(Color.White.copy(alpha = 0.06f), LibChipShape)
                        .border(1.dp, CineArkGlassBorder, LibChipShape)
                },
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) CineArkGoldLight else ArkTextPrimary,
            maxLines = 1,
        )
        if (selected) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(CineArkGoldLight, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "已选中",
                    tint = ArkFocusText,
                    modifier = Modifier.size(12.dp),
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .size(15.dp)
                    .border(1.5.dp, Color.White.copy(alpha = 0.24f), CircleShape),
            )
        }
    }
}

@Composable
internal fun LibraryTypeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .height(36.dp)
            .clip(LibChipShape)
            .then(
                if (selected) {
                    Modifier.background(CinemaGoldButtonBrush, LibChipShape)
                } else {
                    Modifier
                        .background(Color.White.copy(alpha = 0.06f), LibChipShape)
                        .border(1.dp, CineArkGlassBorder, LibChipShape)
                },
            )
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) ArkFocusText else ArkTextPrimary,
            maxLines = 1,
        )
    }
}

@Composable
internal fun LibraryPanelToggleRow(
    label: String,
    subtitle: String? = null,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(LibCardItemShape)
            .background(Color.White.copy(alpha = 0.06f), LibCardItemShape)
            .border(1.dp, CineArkGlassBorder, LibCardItemShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { onToggle(!checked) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CinemaIconBadge(
            icon = Icons.Rounded.Layers,
            tint = CinemaAccentPurpleSoft,
            containerColor = CinemaAccentPurple.copy(alpha = 0.16f),
            borderColor = CinemaAccentPurple.copy(alpha = 0.36f),
            size = 34.dp,
            iconSize = 17.dp,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = LibraryFg,
                maxLines = 1,
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = LibrarySubFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ArkFocusText,
                checkedTrackColor = ArkAccentGold,
                uncheckedThumbColor = ArkTextSecondary,
                uncheckedTrackColor = CineArkControlHover,
            ),
        )
    }
}

/** 顶栏毛玻璃筛选/排序药丸按钮（筛选激活时自动亮起通透暖金玻璃态）。 */
@Composable
internal fun LibraryPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    compact: Boolean = false,
    canFocus: Boolean = true,
    leadingIcon: (@Composable (Color) -> Unit)? = null,
    trailingIcon: (@Composable (Color) -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val contentColor = when {
        focused -> LibraryFocusFg
        active -> CineArkGoldLight
        else -> LibraryFg
    }
    Row(
        modifier = modifier
            .height(if (compact) 36.dp else 42.dp)
            .clip(LibraryPillShape)
            .then(
                when {
                    focused -> Modifier.background(LibraryFocusBg, LibraryPillShape)
                    active -> Modifier
                        .background(CinemaGlassWarmBrush, LibraryPillShape)
                        .border(1.dp, CinemaGlassWarmBorder, LibraryPillShape)
                    else -> Modifier
                        .background(CineArkGlassHighlight, LibraryPillShape)
                        .border(1.dp, CineArkGlassBorder, LibraryPillShape)
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .focusProperties { this.canFocus = canFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = if (compact) 14.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        leadingIcon?.invoke(contentColor)
        Text(
            text = text,
            style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium,
            fontWeight = if (focused || active) FontWeight.Bold else FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        trailingIcon?.invoke(if (focused) LibraryFocusFg else if (active) CineArkGoldLight else LibrarySubFg)
    }
}

/** 圆形毛玻璃调校图标按钮（媒体库选项）。 */
@Composable
internal fun LibraryIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    canFocus: Boolean = true,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(LibraryPillShape)
            .then(
                when {
                    focused -> Modifier.background(LibraryFocusBg, LibraryPillShape)
                    highlighted -> Modifier
                        .background(CinemaGlassWarmBrush, LibraryPillShape)
                        .border(1.dp, CinemaGlassWarmBorder, LibraryPillShape)
                    else -> Modifier
                        .background(CineArkGlassHighlight, LibraryPillShape)
                        .border(1.dp, CineArkGlassBorder, LibraryPillShape)
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .focusProperties { this.canFocus = canFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Tune,
            contentDescription = "媒体库选项",
            tint = when {
                focused -> LibraryFocusFg
                highlighted -> CineArkGoldLight
                else -> LibraryFg
            },
            modifier = Modifier.size(20.dp),
        )
    }
}

/** 海报卡（2:3 比例）。 */
@Composable
internal fun LibraryPosterCard(
    item: LibraryItem,
    modifier: Modifier = Modifier,
    gridFocused: Boolean = false,
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    cardFocusRequester: FocusRequester? = null,
    secondaryFocusRequester: FocusRequester? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
) {
    ArkMediaCard(
        title = item.cardTitleText(),
        subtitle = item.cardSubtitleText(),
        imageUrl = item.imageTag,
        aspectRatio = 2f / 3f,
        cardWidth = null,
        placeholderBrush = LIBRARY_PLACEHOLDER_BRUSHES.getValue(item.type),
        optimizeMaxWidth = 400,
        played = item.userDataPlayed,
        unplayedCount = item.unplayedItemCount,
        rating = item.communityRating,
        showWatchIndicators = showCardWatchIndicators,
        showRatings = showCardRatings,
        rowFocused = gridFocused,
        alwaysShowCaption = true,
        cardGlowEnabled = cardGlowEnabled,
        cardBorderBreathingEnabled = cardBorderBreathingEnabled,
        cardFocusRequester = cardFocusRequester,
        secondaryFocusRequester = secondaryFocusRequester,
        onClick = onClick,
        onLongClick = onLongClick,
        onLongClickLabel = "媒体库选项",
        modifier = modifier,
    )
}
