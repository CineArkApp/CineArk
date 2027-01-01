package app.cineark.tv.feature.account

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PhotoLibrary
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkTextOnGold
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBorderStrong
import app.cineark.tv.core.ui.theme.CineArkBorderSubtle
import app.cineark.tv.core.ui.theme.CineArkControlHover
import app.cineark.tv.core.ui.theme.CineArkControlIdle
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkSurfaceDisabled
import app.cineark.tv.core.ui.theme.CineArkSurfaceElevated
import app.cineark.tv.core.ui.theme.CinemaGlassWarmBorder
import app.cineark.tv.core.ui.theme.CinemaGlassWarmBrush
import app.cineark.tv.core.ui.theme.CinemaInputFieldFocusedBg
import app.cineark.tv.core.ui.theme.CinemaInputFieldIdleBg
import app.cineark.tv.core.ui.theme.CinemaPrimaryPressBorder
import app.cineark.tv.core.ui.theme.CinemaWarmText
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.adaptive.ArkTextField

/** 尚未配置第三方图标包时的静态预留空态卡（不发起无效网络请求）。 */
@Composable
internal fun ThirdPartyIconPackEmptyCard(
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(IconPackEmptyCardShape)
            .background(CineArkGlassFill, IconPackEmptyCardShape)
            .border(1.dp, CineArkGlassBorder, IconPackEmptyCardShape)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(CineArkPrimary.copy(alpha = 0.14f))
                .border(1.dp, CineArkPrimary.copy(alpha = 0.35f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.PhotoLibrary,
                contentDescription = null,
                tint = CineArkGoldLight,
                modifier = Modifier.size(22.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "暂无第三方图标包",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = ArkTextPrimary,
            )
            Text(
                text = "当前请使用服务器默认头像。",
                style = MaterialTheme.typography.bodySmall,
                color = ArkTextSecondary,
            )
        }
    }
}

@Composable
internal fun DefaultAvatarOptionRow(
    defaultAvatarUrl: String?,
    serverType: ServerType,
    fallbackInitial: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        AvatarPickerCircleTile(
            selected = selected,
            sizeDp = 64,
            onClick = onClick,
        ) {
            AccountAvatarCircleContent(
                avatarUrl = defaultAvatarUrl,
                avatarOverride = null,
                fallbackInitial = fallbackInitial,
                serverType = serverType,
                showBrandFallback = true,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "默认头像",
                style = MaterialTheme.typography.titleSmall,
                color = ArkTextPrimary,
            )
            Text(
                text = "默认使用服务器头像或图标。",
                style = MaterialTheme.typography.bodySmall,
                color = ArkTextSecondary,
            )
        }
    }
}

@Composable
internal fun AvatarPickerCircleTile(
    selected: Boolean,
    sizeDp: Int,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.12f else 1f,
        animationSpec = FocusScaleSpec,
        label = "avatarTileScale",
    )
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            },
        contentAlignment = Alignment.Center,
    ) {
        val tileShape = remember(sizeDp) { accountAvatarShape(sizeDp.dp) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(tileShape)
                .background(if (focused) ArkFocusBg else AccountLibraryBackdrop)
                .border(
                    width = when {
                        focused -> 2.5.dp
                        selected -> 2.dp
                        else -> 1.5.dp
                    },
                    color = when {
                        focused -> CineArkGoldLight
                        selected -> ArkAccentGold
                        else -> CineArkGlassHighlight
                    },
                    shape = tileShape,
                )
                .onFocusChanged { focused = it.isFocused || it.hasFocus }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
        if (selected) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(ArkAccentGold)
                    .border(1.5.dp, ArkBgDeep, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "已选中",
                    tint = ArkBgDeep,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
    }
}

/** 共用绘制层药丸按钮（统一 AvatarModeTab / AppearanceActionButton / RouteSubmitPill）。 */
@Composable
internal fun AccountPillButton(
    text: String,
    height: Dp,
    horizontalPadding: Dp,
    textStyle: TextStyle,
    backgroundColor: (focused: Boolean) -> Color,
    contentColor: (focused: Boolean) -> Color,
    fontWeight: (focused: Boolean) -> FontWeight,
    borderColor: ((focused: Boolean) -> Color)? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused && enabled) 1.05f else 1f,
        animationSpec = FocusScaleSpec,
        label = "accountPillScale",
    )
    val bColor = borderColor?.invoke(focused)
    Box(
        modifier
            .height(height)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(PillShape)
            .background(backgroundColor(focused))
            .then(
                if (bColor != null && bColor != Color.Transparent) {
                    Modifier.border(1.dp, bColor, PillShape)
                } else {
                    Modifier
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = horizontalPadding),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = textStyle,
            fontWeight = fontWeight(focused),
            color = contentColor(focused),
        )
    }
}

@Composable
internal fun AvatarModeTab(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.04f else 1f,
        animationSpec = FocusScaleSpec,
        label = "mobileAvatarModeTabScale",
    )
    Box(
        modifier = Modifier
            .height(30.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(PillShape)
            .then(
                when {
                    focused -> Modifier
                        .background(ArkFocusBg, PillShape)
                        .border(1.5.dp, CineArkGoldLight, PillShape)
                    selected -> Modifier
                        .background(CinemaGlassWarmBrush, PillShape)
                        .border(1.dp, CinemaGlassWarmBorder, PillShape)
                    else -> Modifier.background(Color.Transparent, PillShape)
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
            color = when {
                focused -> ArkFocusText
                selected -> CinemaWarmText
                else -> ArkTextSecondary
            },
        )
    }
}

@Composable
internal fun AppearanceActionButton(
    text: String,
    primary: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    AccountPillButton(
        text = text,
        height = 40.dp,
        horizontalPadding = 20.dp,
        textStyle = MaterialTheme.typography.bodyMedium,
        backgroundColor = { focused ->
            when {
                !enabled -> CineArkSurfaceDisabled
                primary -> ArkAccentGold
                focused -> ArkFocusBg
                else -> CineArkGlassHighlight
            }
        },
        contentColor = { focused ->
            when {
                !enabled -> CineArkTextDim
                primary -> ArkTextOnGold
                focused -> ArkFocusText
                else -> ArkTextPrimary
            }
        },
        fontWeight = { focused -> if (primary || focused) FontWeight.Bold else FontWeight.Medium },
        borderColor = { focused ->
            when {
                !enabled -> Color.Transparent
                focused && primary -> CinemaPrimaryPressBorder
                focused -> CineArkGoldLight
                !primary -> CineArkGlassBorder
                else -> Color.Transparent
            }
        },
        enabled = enabled,
        onClick = onClick,
    )
}

@Composable
internal fun AppearanceTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    leadingIcon: ImageVector? = null,
    focusRequester: FocusRequester? = null,
    tag: String? = null,
) {
    ArkTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder,
        textStyle = MaterialTheme.typography.bodyLarge,
        textColor = ArkTextPrimary,
        placeholderColor = CineArkTextDim,
        hintColor = ArkHintGrey,
        cursorColor = ArkAccentGold,
        containerBgDefault = CinemaInputFieldIdleBg,
        containerBgFocused = CinemaInputFieldFocusedBg,
        borderDefault = Color.Transparent,
        borderFocused = CineArkGoldLight,
        borderEditing = ArkAccentGold,
        borderWidthDefault = 0.dp,
        borderWidthFocused = 2.dp,
        cornerRadius = 12.dp,
        height = 48.dp,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalSpacing = 10.dp,
        leadingContent = leadingIcon?.let { icon ->
            {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = ArkHintGrey,
                    modifier = Modifier.size(18.dp),
                )
            }
        },
        containerFocusRequester = focusRequester,
        fieldTestTag = tag,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
    )
}

