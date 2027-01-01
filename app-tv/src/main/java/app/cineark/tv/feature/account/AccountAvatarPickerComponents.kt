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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.adaptive.ArkTextField
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusSubText
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkControlIdle
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.theme.CinemaGlassWarmBorder
import app.cineark.tv.core.ui.theme.CinemaGlassWarmBrush
import app.cineark.tv.core.ui.theme.CinemaIconBadge
import app.cineark.tv.core.ui.theme.CinemaWarmText
import app.cineark.tv.core.ui.theme.CinemaInputFieldFocusedBg
import app.cineark.tv.core.ui.theme.CinemaInputFieldIdleBg
import app.cineark.tv.core.ui.theme.CinemaInputPlaceholderColor
import app.cineark.tv.core.ui.theme.CinemaInputPlaceholderFocusedColor
import app.cineark.tv.core.ui.theme.CinemaRowShape
import app.cineark.tv.core.ui.theme.FocusAttachmentCounter
import app.cineark.tv.core.ui.theme.TvCinemaFocusBorder
import app.cineark.tv.core.ui.theme.trackFocusAttachment
import app.cineark.tv.core.ui.theme.TvCinemaFocusGlassBrush
import app.cineark.tv.core.ui.theme.TvCinemaFocusScaleSpec
import app.cineark.tv.core.ui.theme.TvCinemaPrimaryButton
import app.cineark.tv.core.ui.theme.TvCinemaSecondaryButton

private val AppearanceFieldBgIdle = CinemaInputFieldIdleBg
private val AppearanceFieldBgFocused = CinemaInputFieldFocusedBg

/** 尚未配置第三方图标包时的影院毛玻璃预留空态卡。 */
@Composable
internal fun ThirdPartyIconPackEmptyCard(
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(IconPackEmptyCardShape)
            .background(Color.White.copy(alpha = 0.04f), IconPackEmptyCardShape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        CinemaIconBadge(
            icon = Icons.Filled.PhotoLibrary,
            tint = CineArkGoldLight,
            size = 42.dp,
            iconSize = 21.dp,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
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
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.02f else 1f,
        animationSpec = TvCinemaFocusScaleSpec,
        label = "defaultAvatarRowScale",
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .then(
                when {
                    focused -> Modifier
                        .background(TvCinemaFocusGlassBrush, CinemaRowShape)
                        .border(2.dp, TvCinemaFocusBorder, CinemaRowShape)
                    selected -> Modifier
                        .background(CinemaGlassWarmBrush, CinemaRowShape)
                        .border(1.dp, CinemaGlassWarmBorder, CinemaRowShape)
                    else -> Modifier
                        .background(Color.White.copy(alpha = 0.03f), CinemaRowShape)
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        val defaultTileShape = remember { accountAvatarShape(58.dp) }
        Box(
            modifier = Modifier.size(58.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(defaultTileShape)
                    .background(AccountLibraryBackdrop)
                    .border(
                        width = if (selected || focused) 2.dp else 1.5.dp,
                        color = when {
                            focused -> CineArkGoldLight
                            selected -> CineArkGoldLight
                            else -> CineArkGlassHighlight
                        },
                        shape = defaultTileShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                AccountAvatarCircleContent(
                    avatarUrl = defaultAvatarUrl,
                    avatarOverride = null,
                    fallbackInitial = fallbackInitial,
                    serverType = serverType,
                    showBrandFallback = true,
                    initialFontSizeSp = 22,
                )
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
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "默认头像",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.SemiBold,
                color = if (focused) ArkFocusText else ArkTextPrimary,
            )
            Text(
                text = "默认使用服务器头像或品牌图标。",
                style = MaterialTheme.typography.bodySmall,
                color = if (focused) ArkFocusSubText else ArkTextSecondary,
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
        animationSpec = TvCinemaFocusScaleSpec,
        label = "avatarTileScale",
    )
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .zIndex(if (focused) 1f else 0f)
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
                        selected -> CineArkGoldLight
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

/** 共用绘制层药丸按钮。 */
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
        animationSpec = TvCinemaFocusScaleSpec,
        label = "accountPillScale",
    )
    val bColor = borderColor?.invoke(focused)
    Box(
        modifier
            .height(height)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(PillShape)
            .background(backgroundColor(focused))
            .then(
                if (bColor != null && bColor != Color.Transparent) {
                    Modifier.border(if (focused) 2.dp else 1.dp, bColor, PillShape)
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
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.04f else 1f,
        animationSpec = TvCinemaFocusScaleSpec,
        label = "avatarTabScale",
    )
    Box(
        modifier = modifier
            .height(34.dp)
            .zIndex(if (focused) 1f else 0f)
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
                        .border(2.dp, CineArkGoldLight, PillShape)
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
    if (primary) {
        TvCinemaPrimaryButton(
            text = text,
            enabled = enabled,
            height = 40.dp,
            onClick = onClick,
        )
    } else {
        TvCinemaSecondaryButton(
            text = text,
            enabled = enabled,
            height = 40.dp,
            onClick = onClick,
        )
    }
}

@Composable
internal fun AppearanceTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    leadingIcon: ImageVector? = null,
    focusRequester: FocusRequester? = null,
    focusAttachment: FocusAttachmentCounter? = null,
    nextFocusRequester: FocusRequester? = null,
    tag: String? = null,
) {
    var fieldFocused by remember { mutableStateOf(false) }
    ArkTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = if (focusAttachment != null) Modifier.trackFocusAttachment(focusAttachment) else Modifier,
        placeholder = placeholder,
        textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
        textColor = ArkTextPrimary,
        placeholderColor = if (fieldFocused) CinemaInputPlaceholderFocusedColor else CinemaInputPlaceholderColor,
        hintColor = CineArkGoldLight,
        cursorColor = ArkAccentGold,
        containerBgDefault = AppearanceFieldBgIdle,
        containerBgFocused = AppearanceFieldBgFocused,
        borderDefault = Color.Transparent,
        borderFocused = TvCinemaFocusBorder,
        borderEditing = CineArkGoldLight,
        borderWidthDefault = 0.dp,
        borderWidthFocused = 2.dp,
        cornerRadius = 12.dp,
        height = 48.dp,
        contentPadding = PaddingValues(horizontal = 14.dp),
        horizontalSpacing = 10.dp,
        leadingContent = leadingIcon?.let { icon ->
            {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (fieldFocused) CineArkGoldLight else ArkHintGrey,
                    modifier = Modifier.size(19.dp),
                )
            }
        },
        containerFocusRequester = focusRequester,
        nextFocusRequester = nextFocusRequester,
        fieldTestTag = tag,
        onFocusChanged = { fieldFocused = it },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
    )
}
