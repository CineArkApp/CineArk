package app.cineark.tv.feature.library

import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusSubText
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkMediaCard
import app.cineark.tv.core.ui.theme.ArkTextOnGold
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkControlHover
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CinemaGlassWarmBorder
import app.cineark.tv.core.ui.theme.CinemaGlassWarmBrush
import app.cineark.tv.core.ui.theme.CinemaIconBadge
import app.cineark.tv.core.ui.theme.CinemaWarmText
import app.cineark.tv.core.ui.theme.TvCinemaFocusBorder
import app.cineark.tv.core.ui.theme.TvCinemaFocusGlassBrush
import app.cineark.tv.core.ui.theme.TvCinemaFocusScaleSpec
import app.cineark.tv.feature.server.LibraryItem

private val LibCardItemShape = RoundedCornerShape(13.dp)
private val LibChipShape = RoundedCornerShape(11.dp)
private val LibMiniActionShape = RoundedCornerShape(9.dp)

@Composable
internal fun LibraryOptionsNavRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    focusRequester: FocusRequester? = null,
    onFocused: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.02f else 1f,
        animationSpec = TvCinemaFocusScaleSpec,
        label = "libOptRowScale",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(LibCardItemShape)
            .then(
                if (focused) {
                    Modifier
                        .background(TvCinemaFocusGlassBrush, LibCardItemShape)
                        .border(2.dp, TvCinemaFocusBorder, LibCardItemShape)
                } else {
                    Modifier
                        .background(Color.White.copy(alpha = 0.03f), LibCardItemShape)
                },
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged {
                focused = it.isFocused || it.hasFocus
                if (focused) onFocused?.invoke()
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        CinemaIconBadge(
            icon = icon,
            tint = iconTint,
            containerColor = iconTint.copy(alpha = if (focused) 0.22f else 0.16f),
            borderColor = iconTint.copy(alpha = if (focused) 0.52f else 0.34f),
            size = 32.dp,
            iconSize = 17.dp,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.5.sp),
                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                color = if (focused) ArkFocusText else LibraryFg,
                maxLines = 1,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                color = if (focused) ArkFocusSubText else LibrarySubFg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = if (focused) CineArkGoldLight else LibrarySubFg,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
internal fun LibraryPanelToggleRow(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    subtitle: String? = null,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.02f else 1f,
        animationSpec = TvCinemaFocusScaleSpec,
        label = "libToggleRowScale",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(LibCardItemShape)
            .then(
                when {
                    focused -> Modifier
                        .background(TvCinemaFocusGlassBrush, LibCardItemShape)
                        .border(2.dp, TvCinemaFocusBorder, LibCardItemShape)
                    checked -> Modifier
                        .background(CinemaGlassWarmBrush, LibCardItemShape)
                        .border(1.dp, CinemaGlassWarmBorder, LibCardItemShape)
                    else -> Modifier
                        .background(Color.White.copy(alpha = 0.03f), LibCardItemShape)
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { onToggle(!checked) }
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        CinemaIconBadge(
            icon = icon,
            tint = iconTint,
            containerColor = iconTint.copy(alpha = if (focused) 0.22f else 0.16f),
            borderColor = iconTint.copy(alpha = if (focused) 0.52f else 0.34f),
            size = 32.dp,
            iconSize = 17.dp,
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.5.sp),
                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                color = if (focused) ArkFocusText else LibraryFg,
                maxLines = 1,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                    color = if (focused) ArkFocusSubText else LibrarySubFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ArkTextOnGold,
                checkedTrackColor = ArkAccentGold,
                uncheckedThumbColor = ArkTextSecondary,
                uncheckedTrackColor = CineArkControlHover,
            ),
        )
    }
}

@Composable
internal fun LibraryDirectionCard(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    focusRequester: FocusRequester? = null,
    onFocused: (() -> Unit)? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.03f else 1f,
        animationSpec = TvCinemaFocusScaleSpec,
        label = "libDirCardScale",
    )
    Row(
        modifier = modifier
            .height(42.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(LibChipShape)
            .then(
                when {
                    focused -> Modifier
                        .background(TvCinemaFocusGlassBrush, LibChipShape)
                        .border(2.dp, TvCinemaFocusBorder, LibChipShape)
                    selected -> Modifier
                        .background(CinemaGlassWarmBrush, LibChipShape)
                        .border(1.dp, CinemaGlassWarmBorder, LibChipShape)
                    else -> Modifier
                        .background(Color.White.copy(alpha = 0.03f), LibChipShape)
                },
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged {
                focused = it.isFocused || it.hasFocus
                if (focused) onFocused?.invoke()
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = when {
                focused || selected -> CineArkGoldLight
                else -> ArkTextSecondary
            },
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
            color = when {
                focused -> ArkFocusText
                selected -> CinemaWarmText
                else -> ArkTextPrimary
            },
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
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.02f else 1f,
        animationSpec = TvCinemaFocusScaleSpec,
        label = "libSortOptScale",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(LibChipShape)
            .then(
                when {
                    focused -> Modifier
                        .background(TvCinemaFocusGlassBrush, LibChipShape)
                        .border(2.dp, TvCinemaFocusBorder, LibChipShape)
                    selected -> Modifier
                        .background(CinemaGlassWarmBrush, LibChipShape)
                        .border(1.dp, CinemaGlassWarmBorder, LibChipShape)
                    else -> Modifier
                        .background(Color.White.copy(alpha = 0.03f), LibChipShape)
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
            color = when {
                focused -> ArkFocusText
                selected -> CinemaWarmText
                else -> LibraryFg
            },
            maxLines = 1,
        )
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "已选中",
                tint = CineArkGoldLight,
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

@Composable
internal fun LibraryFilterChip(
    label: String,
    selected: Boolean,
    focusRequester: FocusRequester? = null,
    onFocused: (() -> Unit)? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.03f else 1f,
        animationSpec = TvCinemaFocusScaleSpec,
        label = "libFilterChipScale",
    )
    Row(
        modifier = modifier
            .height(40.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .then(
                when {
                    focused -> Modifier
                        .background(TvCinemaFocusGlassBrush, LibChipShape)
                        .border(2.dp, TvCinemaFocusBorder, LibChipShape)
                    selected -> Modifier
                        .background(CinemaGlassWarmBrush, LibChipShape)
                        .border(1.dp, CinemaGlassWarmBorder, LibChipShape)
                    else -> Modifier
                        .background(Color.White.copy(alpha = 0.03f), LibChipShape)
                },
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged {
                focused = it.isFocused || it.hasFocus
                if (focused) onFocused?.invoke()
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = CineArkGoldLight,
                modifier = Modifier.size(15.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
            color = when {
                focused -> ArkFocusText
                selected -> CinemaWarmText
                else -> ArkTextPrimary
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun LibraryMiniActionChip(
    text: String,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .height(36.dp)
            .then(
                if (focused) {
                    Modifier
                        .background(ArkFocusBg, LibMiniActionShape)
                        .border(2.dp, CineArkGoldLight, LibMiniActionShape)
                } else {
                    Modifier
                        .background(CineArkGlassHighlight, LibMiniActionShape)
                        .border(1.dp, CineArkGlassBorder, LibMiniActionShape)
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = CineArkGoldLight,
                modifier = Modifier.size(14.dp),
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp),
            fontWeight = FontWeight.Bold,
            color = if (focused) ArkFocusText else CineArkGoldLight,
            maxLines = 1,
        )
    }
}

/** 顶栏毛玻璃药丸按钮：激活时暖金玻璃，TV 聚焦时统一高对比实心亮白。 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun LibraryPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    canFocus: Boolean = true,
    leadingIcon: (@Composable (Color) -> Unit)? = null,
    trailingIcon: (@Composable (Color) -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.04f else 1f,
        animationSpec = TvCinemaFocusScaleSpec,
        label = "libHeaderPillScale",
    )
    val contentColor = when {
        focused -> ArkFocusText
        active -> CinemaWarmText
        else -> LibraryFg
    }
    Row(
        modifier = modifier
            .height(42.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .then(
                when {
                    focused -> Modifier
                        .background(TvCinemaFocusGlassBrush, LibraryPillShape)
                        .border(2.dp, TvCinemaFocusBorder, LibraryPillShape)
                    active -> Modifier
                        .background(CinemaGlassWarmBrush, LibraryPillShape)
                        .border(1.dp, CinemaGlassWarmBorder, LibraryPillShape)
                    else -> Modifier
                        .background(CineArkGlassHighlight, LibraryPillShape)
                        .border(1.dp, CineArkGlassBorder, LibraryPillShape)
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .focusProperties {
                this.canFocus = canFocus
                up = FocusRequester.Cancel
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        leadingIcon?.invoke(if (active || focused) CineArkGoldLight else contentColor)
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
            fontWeight = if (focused || active) FontWeight.Bold else FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
        )
        trailingIcon?.invoke(if (focused) CineArkGoldLight else LibrarySubFg)
    }
}

/** 顶栏圆形调校按钮（Tune 图标，42×42dp）：TV 聚焦统一高对比实心亮白。 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun LibraryIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    canFocus: Boolean = true,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = TvCinemaFocusScaleSpec,
        label = "libHeaderIconScale",
    )
    Box(
        modifier = modifier
            .size(42.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .then(
                when {
                    focused -> Modifier
                        .background(TvCinemaFocusGlassBrush, CircleShape)
                        .border(2.dp, TvCinemaFocusBorder, CircleShape)
                    active -> Modifier
                        .background(CinemaGlassWarmBrush, CircleShape)
                        .border(1.dp, CinemaGlassWarmBorder, CircleShape)
                    else -> Modifier
                        .background(CineArkGlassHighlight, CircleShape)
                        .border(1.dp, CineArkGlassBorder, CircleShape)
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .focusProperties {
                this.canFocus = canFocus
                up = FocusRequester.Cancel
            }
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
                focused || active -> CineArkGoldLight
                else -> LibraryFg
            },
            modifier = Modifier.size(21.dp),
        )
        if (active && !focused) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 7.dp, end = 7.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(CineArkPrimary),
            )
        }
    }
}

/** 海报卡（2:3 比例）：Coil 海报加载 + 角标/评分 + 聚光灯聚焦描边缩放；下方居中片名 + 年份。 */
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
        focusScale = 1.06f,
        cardFocusRequester = cardFocusRequester,
        secondaryFocusRequester = secondaryFocusRequester,
        onClick = onClick,
        onLongClick = onLongClick,
        onLongClickLabel = "媒体库选项",
        modifier = modifier,
    )
}
