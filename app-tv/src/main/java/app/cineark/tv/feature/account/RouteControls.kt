package app.cineark.tv.feature.account

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.theme.TvCinemaPrimaryButton
import app.cineark.tv.core.ui.theme.TvCinemaSecondaryButton

@Composable
internal fun RouteFormField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    icon: ImageVector,
    label: String? = null,
    ime: ImeAction = ImeAction.Next,
    keyboardType: KeyboardType = KeyboardType.Text,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    focusRequester: FocusRequester? = null,
    nextFocusRequester: FocusRequester? = null,
    tag: String? = null,
) {
    ArkInputField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        placeholder = placeholder,
        icon = icon,
        ime = ime,
        keyboardType = keyboardType,
        keyboardActions = keyboardActions,
        focusRequester = focusRequester,
        nextFocusRequester = nextFocusRequester,
        tag = tag,
    )
}

@Composable
internal fun RouteSubmitPill(
    text: String,
    enabled: Boolean,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (primary) {
        TvCinemaPrimaryButton(
            text = text,
            enabled = enabled,
            height = 44.dp,
            onClick = onClick,
            modifier = modifier,
        )
    } else {
        TvCinemaSecondaryButton(
            text = text,
            enabled = enabled,
            showIdleBorder = false,
            height = 44.dp,
            onClick = onClick,
            modifier = modifier,
        )
    }
}
