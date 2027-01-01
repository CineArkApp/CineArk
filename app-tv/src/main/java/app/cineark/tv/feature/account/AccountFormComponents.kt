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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CinemaInputFieldFocusedBg
import app.cineark.tv.core.ui.theme.CinemaInputFieldIdleBg
import app.cineark.tv.core.ui.theme.CinemaInputPlaceholderColor
import app.cineark.tv.core.ui.theme.CinemaInputPlaceholderFocusedColor
import app.cineark.tv.core.ui.theme.TvCinemaFocusBorder
import app.cineark.tv.core.ui.theme.TvCinemaFocusGlassBrush
import app.cineark.tv.core.ui.theme.TvCinemaPrimaryButton
import app.cineark.tv.core.ui.theme.TvCinemaSecondaryButton
import app.cineark.tv.core.ui.theme.TvDeferredTextField

private val TvInputBgIdle = CinemaInputFieldIdleBg
private val TvInputBgFocused = CinemaInputFieldFocusedBg
private val TvEyeButtonShape = RoundedCornerShape(10.dp)

/**
 * TV 两段式密码输入框：浏览态不弹输入法，右侧附带清爽可聚焦的显隐切换圆角钮。
 */
@Composable
internal fun AccountPasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String? = "密码",
    placeholder: String = "密码（无密码可留空）",
    focusRequester: FocusRequester? = null,
    nextFocusRequester: FocusRequester? = null,
    onDone: (() -> Unit)? = null,
) {
    var visible by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp),
                fontWeight = FontWeight.Medium,
                color = ArkTextSecondary,
                modifier = Modifier.padding(start = 2.dp),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ArkInputField(
                value = value,
                onValueChange = onValueChange,
                label = null,
                placeholder = placeholder,
                icon = Icons.Filled.Lock,
                ime = ImeAction.Done,
                focusRequester = focusRequester,
                nextFocusRequester = nextFocusRequester,
                modifier = Modifier.weight(1f),
                tag = "login_password_field",
                keyboardType = KeyboardType.Password,
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardActions = if (onDone != null) KeyboardActions(onDone = { onDone() }) else KeyboardActions.Default,
            )
            TvPasswordEyeTile(visible = visible, onClick = { visible = !visible })
        }
    }
}

@Composable
private fun TvPasswordEyeTile(
    visible: Boolean,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = AddAccountScaleSpec,
        label = "tvEyeScale",
    )
    Box(
        modifier = Modifier
            .size(48.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .then(
                if (focused) {
                    Modifier
                        .background(TvCinemaFocusGlassBrush, TvEyeButtonShape)
                        .border(2.dp, TvCinemaFocusBorder, TvEyeButtonShape)
                } else {
                    Modifier
                        .background(TvInputBgIdle, TvEyeButtonShape)
                },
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
            imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
            contentDescription = if (visible) "隐藏密码" else "显示密码",
            tint = when {
                focused || visible -> CineArkGoldLight
                else -> ArkTextSecondary
            },
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * TV 两段式毛玻璃输入框：直接复用四阶段零空窗交接的 [TvDeferredTextField]，
 * 确保方向键单步精确移动、返回键退出编辑不丢焦。
 */
@Composable
internal fun ArkInputField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    icon: ImageVector,
    ime: ImeAction,
    modifier: Modifier = Modifier,
    label: String? = null,
    focusRequester: FocusRequester? = null,
    nextFocusRequester: FocusRequester? = null,
    tag: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    var fieldFocused by remember { mutableStateOf(false) }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp),
                fontWeight = FontWeight.Medium,
                color = if (fieldFocused) CineArkGoldLight else ArkTextSecondary,
                modifier = Modifier.padding(start = 2.dp),
            )
        }
        TvDeferredTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            label = null,
            placeholder = placeholder,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
            textColor = ArkTextPrimary,
            placeholderColor = if (fieldFocused) CinemaInputPlaceholderFocusedColor else CinemaInputPlaceholderColor,
            hintColor = CineArkGoldLight,
            cursorColor = ArkAccentGold,
            containerBgDefault = TvInputBgIdle,
            containerBgFocused = TvInputBgFocused,
            borderDefault = Color.Transparent,
            borderFocused = TvCinemaFocusBorder,
            borderEditing = CineArkGoldLight,
            borderWidthDefault = 0.dp,
            borderWidthFocused = 2.dp,
            cornerRadius = 12.dp,
            height = 48.dp,
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalSpacing = 10.dp,
            leadingContent = {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (fieldFocused) CineArkGoldLight else ArkTextSecondary,
                    modifier = Modifier.size(19.dp),
                )
            },
            containerFocusRequester = focusRequester,
            nextFocusRequester = nextFocusRequester,
            fieldTestTag = tag,
            onFocusChanged = { fieldFocused = it },
            visualTransformation = visualTransformation,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ime),
            keyboardActions = keyboardActions,
        )
    }
}

@Composable
internal fun AddAccountSubmitButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
) {
    TvCinemaPrimaryButton(
        text = text,
        onClick = onClick,
        enabled = enabled,
        loading = loading,
        height = 46.dp,
        modifier = modifier,
    )
}

@Composable
internal fun AddAccountGhostPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TvCinemaSecondaryButton(
        text = text,
        onClick = onClick,
        height = 44.dp,
        modifier = modifier,
    )
}
