package app.cineark.tv.feature.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.adaptive.ArkTextField
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.theme.CinemaInputFieldFocusedBg
import app.cineark.tv.core.ui.theme.CinemaInputFieldIdleBg
import app.cineark.tv.core.ui.theme.CinemaPrimaryButton
import app.cineark.tv.core.ui.theme.CinemaSecondaryButton

private val RouteFieldBgIdle = CinemaInputFieldIdleBg
private val RouteFieldBgFocused = CinemaInputFieldFocusedBg

@Composable
internal fun RouteFormField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    icon: ImageVector,
    label: String? = null,
    focusRequester: FocusRequester? = null,
    nextFocusRequester: FocusRequester? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    onDone: (() -> Unit)? = null,
    tag: String? = null,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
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
                .fillMaxWidth()
                .then(if (tag != null) Modifier.testTag(tag) else Modifier),
            placeholder = placeholder,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.5.sp),
            textColor = ArkTextPrimary,
            placeholderColor = CineArkTextDim,
            hintColor = ArkHintGrey,
            cursorColor = ArkAccentGold,
            containerBgDefault = RouteFieldBgIdle,
            containerBgFocused = RouteFieldBgFocused,
            borderDefault = CineArkGlassBorder,
            borderFocused = CineArkGoldLight,
            borderEditing = CineArkGoldLight,
            borderWidthDefault = 1.dp,
            borderWidthFocused = 1.5.dp,
            cornerRadius = 12.dp,
            height = 50.dp,
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalSpacing = 10.dp,
            leadingContent = {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = ArkTextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            },
            containerFocusRequester = focusRequester,
            fieldTestTag = tag,
            keyboardOptions = KeyboardOptions(
                keyboardType = keyboardType,
                imeAction = if (nextFocusRequester != null) ImeAction.Next else ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(
                onNext = { nextFocusRequester?.requestFocus() },
                onDone = {
                    if (onDone != null) onDone() else nextFocusRequester?.requestFocus()
                },
            ),
        )
    }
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
        CinemaPrimaryButton(
            text = text,
            onClick = onClick,
            enabled = enabled,
            height = 46.dp,
            modifier = modifier,
        )
    } else {
        CinemaSecondaryButton(
            text = text,
            onClick = onClick,
            enabled = enabled,
            height = 46.dp,
            modifier = modifier,
        )
    }
}
