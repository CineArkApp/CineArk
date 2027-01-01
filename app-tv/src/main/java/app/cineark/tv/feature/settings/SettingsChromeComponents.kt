package app.cineark.tv.feature.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.ArkTextField
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkSurfaceElevated
import app.cineark.tv.core.ui.theme.TvDeferredInputPhase
import app.cineark.tv.core.ui.theme.tvDeferredContainerCanFocus
import app.cineark.tv.core.ui.theme.tvDeferredContainerUsesLeftRail

private val RailItemShape = RoundedCornerShape(13.dp)
internal val StatusBannerShape = RoundedCornerShape(8.dp)
internal val SettingsHeaderShape = RoundedCornerShape(14.dp)
internal val SettingsIconBoxShape = RoundedCornerShape(9.dp)
private val RailIndicatorShape = RoundedCornerShape(2.dp)
internal val LicenseReaderShape = RoundedCornerShape(12.dp)

@Composable
internal fun SettingsStatusBanner(text: String, accent: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .clip(StatusBannerShape)
            .background(accent.copy(alpha = 0.12f))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun CategoryRailItem(
    category: SettingsCategory,
    selected: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    subtitle: String = category.subtitle,
) {
    var focused by remember { mutableStateOf(false) }
    val showFocused = focused && enabled && selected
    val scaleState = animateFloatAsState(
        targetValue = if (showFocused) 1.025f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 700f),
        label = "railItemScale",
    )
    val bgState = animateColorAsState(
        targetValue = when {
            showFocused -> SettingsDeckPalette.RowFocusBg
            selected -> CineArkSurfaceElevated
            else -> Color.Transparent
        },
        animationSpec = tween(130),
        label = "railItemBg",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(RailItemShape)
            .drawBehind { drawRect(bgState.value) }
            .border(
                width = if (showFocused) 2.dp else 1.dp,
                color = when {
                    showFocused -> SettingsDeckPalette.RowFocusBorder
                    selected -> category.accent.copy(alpha = 0.36f)
                    else -> Color.Transparent
                },
                shape = RailItemShape,
            )
            .focusProperties { canFocus = enabled }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused && enabled) onFocus()
            }
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 9.dp),
    ) {
        if (selected && !showFocused) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(3.dp)
                    .height(22.dp)
                    .clip(RailIndicatorShape)
                    .background(category.accent),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = if (selected && !showFocused) 7.dp else 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(SettingsIconBoxShape)
                    .background(
                        when {
                            showFocused -> category.accent.copy(alpha = 0.22f)
                            selected -> category.accent.copy(alpha = 0.18f)
                            else -> CineArkGlassHighlight
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = category.icon,
                    contentDescription = null,
                    tint = when {
                        showFocused || selected -> category.accent
                        else -> SettingsDeckPalette.TextSecondary
                    },
                    modifier = Modifier.size(16.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = category.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (selected || showFocused) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (showFocused) SettingsDeckPalette.RowFocusText else SettingsDeckPalette.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (showFocused) SettingsDeckPalette.RowFocusSubText else SettingsDeckPalette.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

internal typealias DeferredInputPhase = TvDeferredInputPhase

internal fun deferredContainerCanFocus(phase: DeferredInputPhase): Boolean =
    tvDeferredContainerCanFocus(phase)

internal fun deferredContainerUsesLeftRail(phase: DeferredInputPhase): Boolean =
    tvDeferredContainerUsesLeftRail(phase)

/** 设置页两段式输入框：复用统一四阶段零空窗 [TvDeferredTextField]。 */
@Composable
internal fun SettingsDeferredTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    accent: Color,
    leftFocusTarget: FocusRequester? = null,
    onFocusInspect: (() -> Unit)? = null,
    onDoneCommit: () -> Unit = {},
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardType: KeyboardType = KeyboardType.Text,
    modifier: Modifier = Modifier,
) {
    ArkTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = label,
        labelInside = false,
        placeholder = placeholder,
        textStyle = MaterialTheme.typography.bodyMedium,
        textColor = SettingsDeckPalette.TextPrimary,
        placeholderColor = SettingsDeckPalette.TextMuted,
        labelDefaultColor = SettingsDeckPalette.TextSecondary,
        hintColor = accent,
        cursorColor = accent,
        containerBgDefault = CineArkBg,
        containerBgFocused = SettingsDeckPalette.RowFocusBg,
        borderDefault = CineArkGlassBorderStrong,
        borderFocused = SettingsDeckPalette.RowFocusBorder,
        borderWidthDefault = 1.dp,
        borderWidthFocused = 2.dp,
        cornerRadius = 10.dp,
        height = 48.dp,
        contentPadding = PaddingValues(horizontal = 14.dp),
        horizontalSpacing = 10.dp,
        leftFocusTarget = leftFocusTarget,
        onFocusChanged = { focused -> if (focused) onFocusInspect?.invoke() },
        visualTransformation = visualTransformation,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, keyboardType = keyboardType),
        keyboardActions = KeyboardActions(onDone = { onDoneCommit() }),
    )
}
