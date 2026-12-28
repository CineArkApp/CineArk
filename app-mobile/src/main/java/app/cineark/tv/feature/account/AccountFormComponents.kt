package app.cineark.tv.feature.account

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.ArkTextField
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBorderStrong
import app.cineark.tv.core.ui.theme.CineArkControlHover
import app.cineark.tv.core.ui.theme.CineArkControlIdle
import app.cineark.tv.core.ui.theme.CineArkSurfaceDisabled
import app.cineark.tv.core.ui.theme.CineArkTextDim

/**
 * 两段式 TV 输入框：
 * - 浏览态（光标落在此处）：仅聚焦外层容器，不触发输入法；显示高亮白描边与「按确认键输入」提示。
 * - 编辑态（按确认键/点击后）：切入 BasicTextField 并主动唤起输入法；按返回/上下键/完成退出并隐藏键盘。
 */
@Composable
internal fun AccountPasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    focusRequester: FocusRequester? = null,
    nextFocusRequester: FocusRequester? = null,
) {
    var visible by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ArkInputField(
            value = value,
            onValueChange = onValueChange,
            placeholder = "密码",
            icon = Icons.Filled.Lock,
            ime = ImeAction.Done,
            focusRequester = focusRequester,
            nextFocusRequester = nextFocusRequester,
            modifier = Modifier.weight(1f),
            tag = "login_password_field",
            keyboardType = KeyboardType.Password,
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            semanticsModifier = if (visible) Modifier else Modifier.semantics { password() },
        )
        PasswordVisibilityButton(visible) { visible = !visible }
    }
}

@Composable
internal fun ArkInputField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    icon: ImageVector,
    ime: ImeAction,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    nextFocusRequester: FocusRequester? = null,
    tag: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    semanticsModifier: Modifier = Modifier,
) {
    ArkTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .then(semanticsModifier)
            .fillMaxWidth()
            .then(if (tag != null) Modifier.testTag(tag) else Modifier),
        placeholder = placeholder,
        textStyle = MaterialTheme.typography.bodyLarge,
        textColor = ArkTextPrimary,
        placeholderColor = CineArkTextDim,
        hintColor = ArkHintGrey,
        cursorColor = ArkAccentGold,
        containerBgDefault = CineArkControlIdle,
        containerBgFocused = CineArkControlHover,
        borderDefault = CineArkBorderStrong,
        borderFocused = ArkAccentGold,
        borderWidthDefault = 1.dp,
        borderWidthFocused = 2.dp,
        cornerRadius = 12.dp,
        height = 52.dp,
        horizontalSpacing = 12.dp,
        leadingContent = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = ArkTextSecondary,
                modifier = Modifier.size(20.dp),
            )
        },
        containerFocusRequester = focusRequester,
        visualTransformation = visualTransformation,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ime),
        keyboardActions = KeyboardActions(
            onNext = { nextFocusRequester?.requestFocus() },
            onDone = { nextFocusRequester?.requestFocus() },
        ),
    )
}

/** 「连接并登录」主按钮：浅白底深字，聚焦 GPU 缩放不引发重排。 */
@Composable
internal fun AddAccountSubmitButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused && enabled) 1.05f else 1f,
        animationSpec = AddAccountScaleSpec,
        label = "addAccountSubmitScale",
    )
    Box(
        modifier
            .width(137.dp)
            .height(48.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(AddAccountPillShape)
            .background(
                when {
                    !enabled -> CineArkSurfaceDisabled
                    focused -> ArkFocusBg
                    else -> ArkAccentGold
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (enabled) ArkFocusText else CineArkTextDim,
        )
    }
}

/** 「恢复备份」幽灵按钮：与「连接并登录」等高并排，聚焦反白。 */
@Composable
internal fun AddAccountGhostPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.05f else 1f,
        animationSpec = AddAccountScaleSpec,
        label = "addAccountGhostScale",
    )
    Box(
        modifier
            .height(48.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(AddAccountPillShape)
            .background(if (focused) ArkFocusBg else Color.Transparent)
            .border(1.dp, if (focused) Color.Transparent else CineArkBorderStrong, AddAccountPillShape)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleSmall,
            color = if (focused) ArkFocusText else ArkTextSecondary,
        )
    }
}
