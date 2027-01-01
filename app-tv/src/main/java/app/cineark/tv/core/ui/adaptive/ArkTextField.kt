package app.cineark.tv.core.ui.adaptive

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.TvCardBg
import app.cineark.tv.core.ui.theme.TvCardBorder
import app.cineark.tv.core.ui.theme.TvCardFocusedBg
import app.cineark.tv.core.ui.theme.TvDeferredTextField
import app.cineark.tv.core.ui.theme.TvFocusAccent

/**
 * 三端统一单行输入框：
 * - TV（`useDeferredTextInput == true`）：直接委派现有四阶段 `TvDeferredTextField`（浏览态不弹输入法）
 * - Phone / Tablet / Desktop：直出标准 `BasicTextField`，点击即编辑，支持 Tab/Enter/Ctrl+A/C/V
 */
@Composable
fun ArkTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    labelInside: Boolean = true,
    placeholder: String? = null,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    textColor: Color = ArkTextPrimary,
    placeholderColor: Color = ArkHintGrey,
    labelDefaultColor: Color = ArkTextSecondary,
    hintColor: Color = TvFocusAccent,
    cursorColor: Color = TvFocusAccent,
    containerBgDefault: Color = TvCardBg,
    containerBgFocused: Color = TvCardFocusedBg,
    borderDefault: Color = TvCardBorder,
    borderFocused: Color = TvFocusAccent,
    borderEditing: Color = borderFocused,
    borderWidthDefault: Dp = 1.dp,
    borderWidthFocused: Dp = 2.dp,
    cornerRadius: Dp = 10.dp,
    height: Dp? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    horizontalSpacing: Dp = 10.dp,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    leftFocusTarget: FocusRequester? = null,
    containerFocusRequester: FocusRequester? = null,
    nextFocusRequester: FocusRequester? = null,
    fieldTestTag: String? = null,
    onFocusChanged: ((Boolean) -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    if (LocalArkUiProfile.current.useDeferredTextInput) {
        TvDeferredTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            label = label,
            labelInside = labelInside,
            placeholder = placeholder,
            textStyle = textStyle,
            textColor = textColor,
            placeholderColor = placeholderColor,
            labelDefaultColor = labelDefaultColor,
            hintColor = hintColor,
            cursorColor = cursorColor,
            containerBgDefault = containerBgDefault,
            containerBgFocused = containerBgFocused,
            borderDefault = borderDefault,
            borderFocused = borderFocused,
            borderEditing = borderEditing,
            borderWidthDefault = borderWidthDefault,
            borderWidthFocused = borderWidthFocused,
            cornerRadius = cornerRadius,
            height = height,
            contentPadding = contentPadding,
            horizontalSpacing = horizontalSpacing,
            leadingContent = leadingContent,
            leftFocusTarget = leftFocusTarget,
            containerFocusRequester = containerFocusRequester,
            nextFocusRequester = nextFocusRequester,
            fieldTestTag = fieldTestTag,
            onFocusChanged = onFocusChanged,
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
        )
        return
    }

    var focused by remember { mutableStateOf(false) }
    var textFieldValue by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (textFieldValue.text != value) {
        textFieldValue = TextFieldValue(value, TextRange(value.length))
    }
    val shape = RoundedCornerShape(cornerRadius)
    val hasExternalLabel = !labelInside && !label.isNullOrBlank()
    val containerModifier = (if (hasExternalLabel) Modifier.fillMaxWidth() else modifier)
        .then(if (height != null) Modifier.height(height) else Modifier)
        .clip(shape)
        .background(if (focused) containerBgFocused else containerBgDefault)
        .border(
            width = if (focused) borderWidthFocused else borderWidthDefault,
            color = if (focused) borderEditing else borderDefault,
            shape = shape,
        )
        .padding(contentPadding)

    @Composable
    fun DirectInputRow() {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(horizontalSpacing),
        ) {
            leadingContent?.invoke()
            BasicTextField(
                value = textFieldValue,
                onValueChange = { next ->
                    textFieldValue = next
                    if (next.text != value) onValueChange(next.text)
                },
                singleLine = true,
                cursorBrush = SolidColor(cursorColor),
                textStyle = textStyle.copy(color = textColor),
                visualTransformation = visualTransformation,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (textFieldValue.text.isEmpty() && !placeholder.isNullOrEmpty()) {
                            Text(
                                text = placeholder,
                                style = textStyle,
                                color = placeholderColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        inner()
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (containerFocusRequester != null) {
                            Modifier.focusRequester(containerFocusRequester)
                        } else {
                            Modifier
                        },
                    )
                    .onFocusChanged { st ->
                        focused = st.isFocused
                        onFocusChanged?.invoke(st.isFocused)
                    },
            )
            trailingContent?.invoke()
        }
    }

    if (hasExternalLabel) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = label.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = if (focused) borderFocused else labelDefaultColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box(
                modifier = containerModifier,
                contentAlignment = Alignment.CenterStart,
            ) {
                DirectInputRow()
            }
        }
    } else if (!label.isNullOrBlank()) {
        Column(
            modifier = containerModifier,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (focused) borderFocused else labelDefaultColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            DirectInputRow()
        }
    } else {
        Box(
            modifier = containerModifier,
            contentAlignment = Alignment.CenterStart,
        ) {
            DirectInputRow()
        }
    }
}
