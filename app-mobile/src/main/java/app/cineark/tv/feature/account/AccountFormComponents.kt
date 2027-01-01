package app.cineark.tv.feature.account

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.adaptive.ArkTextField
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.theme.CinemaInputFieldFocusedBg
import app.cineark.tv.core.ui.theme.CinemaInputFieldIdleBg
import app.cineark.tv.core.ui.theme.CinemaPrimaryButton

private val InputFieldBgIdle = CinemaInputFieldIdleBg
private val InputFieldBgFocused = CinemaInputFieldFocusedBg
private val InlineEyeShape = RoundedCornerShape(8.dp)

/** 移动端密码输入框（内置右侧显隐切换按钮，保持与服务器/用户名输入框完全齐宽）。 */
@Composable
internal fun AccountPasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = "密码",
    placeholder: String = "密码（无密码可留空）",
    focusRequester: FocusRequester? = null,
    nextFocusRequester: FocusRequester? = null,
    onDone: (() -> Unit)? = null,
) {
    var visible by remember { mutableStateOf(false) }
    ArkInputField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        placeholder = placeholder,
        icon = Icons.Filled.Lock,
        ime = ImeAction.Done,
        focusRequester = focusRequester,
        nextFocusRequester = nextFocusRequester,
        onDone = onDone,
        modifier = modifier,
        tag = "login_password_field",
        keyboardType = KeyboardType.Password,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        semanticsModifier = if (visible) Modifier else Modifier.semantics { password() },
        trailingContent = {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(InlineEyeShape)
                    .background(if (visible) CineArkGlassHighlight else Color.Transparent, InlineEyeShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { visible = !visible },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    contentDescription = if (visible) "隐藏密码" else "显示密码",
                    tint = if (visible) CineArkGoldLight else ArkTextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        },
    )
}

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
    onDone: (() -> Unit)? = null,
    tag: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    semanticsModifier: Modifier = Modifier,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                fontWeight = FontWeight.Medium,
                color = ArkTextSecondary,
                modifier = Modifier.padding(start = 2.dp),
            )
        }
        ArkTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .then(semanticsModifier)
                .fillMaxWidth()
                .then(if (tag != null) Modifier.testTag(tag) else Modifier),
            placeholder = placeholder,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.5.sp),
            textColor = ArkTextPrimary,
            placeholderColor = CineArkTextDim,
            hintColor = ArkHintGrey,
            cursorColor = ArkAccentGold,
            containerBgDefault = InputFieldBgIdle,
            containerBgFocused = InputFieldBgFocused,
            borderDefault = CineArkGlassBorder,
            borderFocused = CineArkGoldLight,
            borderWidthDefault = 1.dp,
            borderWidthFocused = 1.5.dp,
            cornerRadius = 12.dp,
            height = 50.dp,
            contentPadding = PaddingValues(start = 14.dp, end = if (trailingContent != null) 8.dp else 14.dp),
            horizontalSpacing = 10.dp,
            leadingContent = {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = ArkTextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            },
            trailingContent = trailingContent,
            containerFocusRequester = focusRequester,
            visualTransformation = visualTransformation,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ime),
            keyboardActions = KeyboardActions(
                onNext = { nextFocusRequester?.requestFocus() },
                onDone = {
                    if (onDone != null) onDone() else nextFocusRequester?.requestFocus()
                },
            ),
        )
    }
}

/** 琥珀金渐变主提交按钮（支持加载圈）。 */
@Composable
internal fun AddAccountSubmitButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
) {
    CinemaPrimaryButton(
        text = text,
        onClick = onClick,
        enabled = enabled,
        loading = loading,
        height = 48.dp,
        modifier = modifier,
    )
}

/** 轻量毛玻璃次级胶囊按钮。 */
@Composable
internal fun AddAccountGhostPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(AddAccountFieldShape)
            .background(CineArkGlassHighlight, AddAccountFieldShape)
            .border(1.dp, CineArkGlassBorder, AddAccountFieldShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium,
            color = ArkTextPrimary,
        )
    }
}
