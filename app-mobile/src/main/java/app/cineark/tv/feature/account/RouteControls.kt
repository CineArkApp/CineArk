package app.cineark.tv.feature.account

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkBtnUnfocused
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.CineArkBorderStrong
import app.cineark.tv.core.ui.theme.CineArkControlHover
import app.cineark.tv.core.ui.theme.CineArkControlIdle
import app.cineark.tv.core.ui.theme.CineArkSurfaceDisabled
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.adaptive.ArkTextField

@Composable
internal fun RouteFormField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    icon: ImageVector,
    focusRequester: FocusRequester? = null,
    tag: String? = null,
) {
    ArkTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder,
        textStyle = MaterialTheme.typography.titleMedium,
        textColor = ArkTextPrimary,
        placeholderColor = CineArkTextDim,
        hintColor = ArkHintGrey,
        cursorColor = ArkTextPrimary,
        containerBgDefault = CineArkControlIdle,
        containerBgFocused = CineArkControlHover,
        borderDefault = CineArkBorderStrong,
        borderFocused = ArkFocusBg,
        borderEditing = ArkAccentGold,
        borderWidthDefault = 1.dp,
        borderWidthFocused = 2.dp,
        cornerRadius = 12.dp,
        height = 60.dp,
        contentPadding = PaddingValues(horizontal = 18.dp),
        horizontalSpacing = 14.dp,
        leadingContent = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = ArkHintGrey,
                modifier = Modifier.size(20.dp),
            )
        },
        containerFocusRequester = focusRequester,
        fieldTestTag = tag,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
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
    AccountPillButton(
        text = text,
        height = 48.dp,
        horizontalPadding = 28.dp,
        textStyle = MaterialTheme.typography.titleMedium,
        backgroundColor = { focused ->
            when {
                !enabled -> CineArkSurfaceDisabled
                focused || primary -> ArkFocusBg
                else -> ArkBtnUnfocused
            }
        },
        contentColor = { focused ->
            when {
                !enabled -> ArkHintGrey
                primary || focused -> ArkFocusText
                else -> ArkTextPrimary
            }
        },
        fontWeight = { FontWeight.Bold },
        enabled = enabled,
        onClick = onClick,
        modifier = modifier,
    )
}
