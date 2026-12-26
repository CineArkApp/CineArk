package app.cineark.tv.feature.account

import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.ArkTextField
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.CineArkBorderStrong
import app.cineark.tv.core.ui.theme.CineArkControlHover
import app.cineark.tv.core.ui.theme.CineArkControlIdle
import app.cineark.tv.core.ui.theme.CineArkSurfaceDisabled
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.theme.TvCardBorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import app.cineark.tv.feature.library.placeholderColor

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
) {
    if (!LocalArkUiProfile.current.useDeferredTextInput) {
        ArkTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier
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
        return
    }
    val containerFocus = focusRequester ?: remember { FocusRequester() }
    val inputFocus = remember { FocusRequester() }
    var containerFocused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var inputEverFocused by remember(editing) { mutableStateOf(false) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    fun exitEditing(moveNext: Boolean = false, moveDir: FocusDirection? = null) {
        editing = false
        keyboardController?.hide()
        scope.launch {
            yield()
            runCatching {
                if (moveNext && nextFocusRequester != null) {
                    nextFocusRequester.requestFocus()
                } else {
                    containerFocus.requestFocus()
                    if (moveDir != null) focusManager.moveFocus(moveDir)
                }
            }
        }
    }

    ArkBackHandler(enabled = editing) { exitEditing() }

    LaunchedEffect(editing) {
        if (editing) {
            yield()
            runCatching { inputFocus.requestFocus() }
            keyboardController?.show()
        }
    }

    Row(
        modifier
            .fillMaxWidth()
            .height(58.dp)
            .clip(AddAccountFieldShape)
            .background(if (editing || containerFocused) CineArkControlHover else CineArkControlIdle)
            .border(
                width = if (editing || containerFocused) 2.dp else 1.dp,
                color = when {
                    editing -> ArkAccentGold
                    containerFocused -> ArkFocusBg
                    else -> CineArkBorderStrong
                },
                shape = AddAccountFieldShape,
            )
            .focusRequester(containerFocus)
            .onFocusChanged { containerFocused = it.isFocused }
            .onPreviewKeyEvent { ev ->
                if (!editing && ev.type == KeyEventType.KeyDown &&
                    (ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter)
                ) {
                    editing = true
                    true
                } else false
            }
            .clickable(
                enabled = !editing,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { editing = true }
            .focusable(enabled = !editing)
            .padding(start = 22.dp, end = 18.dp)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (editing || containerFocused) ArkAccentGold else ArkTextSecondary,
            modifier = Modifier.size(20.dp),
        )
        if (!editing) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = if (value.isEmpty()) placeholder else visualTransformation.filter(androidx.compose.ui.text.AnnotatedString(value)).text.text,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (value.isEmpty()) CineArkTextDim else ArkTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (containerFocused && LocalArkUiProfile.current.isTv) {
                Text(
                    text = "确定输入",
                    style = MaterialTheme.typography.labelSmall,
                    color = ArkHintGrey,
                )
            }
        } else {
            androidx.compose.foundation.text.BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                cursorBrush = androidx.compose.ui.graphics.SolidColor(ArkAccentGold),
                textStyle = MaterialTheme.typography.titleMedium.copy(color = ArkTextPrimary),
                visualTransformation = visualTransformation,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ime),
                keyboardActions = KeyboardActions(
                    onNext = { exitEditing(moveNext = true) },
                    onDone = { exitEditing() },
                ),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            Text(
                                placeholder,
                                style = MaterialTheme.typography.titleMedium,
                                color = CineArkTextDim,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        inner()
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(inputFocus)
                    .onFocusChanged { st ->
                        if (st.isFocused) {
                            inputEverFocused = true
                        } else if (inputEverFocused) {
                            editing = false
                            keyboardController?.hide()
                        }
                    }
                    .onPreviewKeyEvent { ev ->
                        when {
                            ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp -> {
                                exitEditing(moveDir = FocusDirection.Up)
                                true
                            }
                            ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown -> {
                                exitEditing(moveDir = FocusDirection.Down)
                                true
                            }
                            ev.type == KeyEventType.KeyDown && ev.key == Key.Escape -> {
                                exitEditing()
                                true
                            }
                            else -> false
                        }
                    },
            )
        }
    }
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

/** 二维码图：有 URL 时渲染真实二维码（zxing），无则显示占位块。 */
@Composable
internal fun QrCodeImage(content: String?, modifier: Modifier = Modifier) {
    val bitmap by produceState<android.graphics.Bitmap?>(null, content) {
        value = null
        if (!content.isNullOrBlank()) value = withContext(Dispatchers.Default) {
            runCatching { QrLoginServer.qrBitmap(content) }
                .onFailure { android.util.Log.e("QrCodeImage", "qr encode failed", it) }
                .getOrNull()
        }
    }
    Box(
        modifier = modifier
            .background(Color.White, AddAccountQrShape)
            .border(1.dp, TvCardBorder, AddAccountQrShape),
        contentAlignment = Alignment.Center,
    ) {
        val code = bitmap
        if (code != null) {
            Image(
                bitmap = code.asImageBitmap(),
                contentDescription = "添加账号二维码",
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text("二维码", color = CardIdleBg, style = MaterialTheme.typography.bodySmall)
        }
    }
}
