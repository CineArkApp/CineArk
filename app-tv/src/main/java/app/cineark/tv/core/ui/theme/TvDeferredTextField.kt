package app.cineark.tv.core.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.os.SystemClock
import android.util.LruCache
import android.view.inputmethod.InputMethodManager
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkInputMode
import app.cineark.tv.core.ui.adaptive.ArkTextField
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** TV 两段式输入框焦点状态机：四阶段零空窗交接，避免 FocusTarget 提前摘除导致跳焦。 */
enum class TvDeferredInputPhase {
    BROWSING,
    ENTERING_EDIT,
    EDITING,
    EXITING_EDIT,
}

fun tvDeferredContainerCanFocus(phase: TvDeferredInputPhase): Boolean =
    phase != TvDeferredInputPhase.EDITING

fun tvDeferredContainerUsesLeftRail(phase: TvDeferredInputPhase): Boolean =
    phase == TvDeferredInputPhase.BROWSING

/**
 * 统一电视端两段式延迟输入框：
 * - 浏览态不唤起输入法，按确定键/点击进入编辑态；
 * - 四阶段零空窗焦点交接（BROWSING → ENTERING_EDIT → EDITING → EXITING_EDIT）；
 * - 支持内嵌/外置标签、前置图标、左侧栏焦点逃逸、测试标签及全套 KeyboardActions 回调。
 */
@Composable
fun TvDeferredTextField(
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
    containerBgFocused: Color = CineArkFocusSurface,
    borderDefault: Color = TvCardBorder,
    borderFocused: Color = CineArkFocusBorder,
    borderEditing: Color = borderFocused,
    borderWidthDefault: Dp = 1.dp,
    borderWidthFocused: Dp = 2.dp,
    cornerRadius: Dp = 10.dp,
    height: Dp? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    horizontalSpacing: Dp = 10.dp,
    leadingContent: (@Composable () -> Unit)? = null,
    leftFocusTarget: FocusRequester? = null,
    containerFocusRequester: FocusRequester? = null,
    nextFocusRequester: FocusRequester? = null,
    fieldTestTag: String? = null,
    onFocusChanged: ((Boolean) -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val containerFocus = containerFocusRequester ?: remember { FocusRequester() }
    val inputFocus = remember { FocusRequester() }
    var containerFocused by remember { mutableStateOf(false) }
    var phase by remember { mutableStateOf(TvDeferredInputPhase.BROWSING) }
    var swallowConfirmKeyUp by remember { mutableStateOf(false) }
    var pendingExitMoveDir by remember { mutableStateOf<FocusDirection?>(null) }
    var textFieldValue by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (textFieldValue.text != value) {
        textFieldValue = TextFieldValue(value, TextRange(value.length))
    }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val view = LocalView.current

    fun showSoftKeyboard() {
        keyboardController?.show()
        val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
    }

    fun requestEnterEdit() {
        if (phase == TvDeferredInputPhase.BROWSING) {
            textFieldValue = TextFieldValue(value, TextRange(value.length))
            phase = TvDeferredInputPhase.ENTERING_EDIT
        }
    }

    fun requestExitEdit(moveDir: FocusDirection? = null) {
        if (phase == TvDeferredInputPhase.ENTERING_EDIT || phase == TvDeferredInputPhase.EDITING) {
            pendingExitMoveDir = moveDir
            keyboardController?.hide()
            phase = TvDeferredInputPhase.EXITING_EDIT
        }
    }

    ArkBackHandler(enabled = phase != TvDeferredInputPhase.BROWSING) { requestExitEdit() }

    LaunchedEffect(phase == TvDeferredInputPhase.ENTERING_EDIT) {
        if (phase != TvDeferredInputPhase.ENTERING_EDIT) return@LaunchedEffect
        withFrameNanos { }
        runCatching { inputFocus.requestFocus() }
        delay(80)
        if (phase == TvDeferredInputPhase.ENTERING_EDIT) {
            runCatching { inputFocus.requestFocus() }
            delay(120)
        }
        if (phase == TvDeferredInputPhase.ENTERING_EDIT) {
            phase = TvDeferredInputPhase.BROWSING
        }
    }

    LaunchedEffect(phase == TvDeferredInputPhase.EDITING) {
        if (phase != TvDeferredInputPhase.EDITING) return@LaunchedEffect
        withFrameNanos { }
        showSoftKeyboard()
        delay(60)
        if (phase == TvDeferredInputPhase.EDITING) {
            showSoftKeyboard()
        }
    }

    LaunchedEffect(phase == TvDeferredInputPhase.EXITING_EDIT) {
        if (phase != TvDeferredInputPhase.EXITING_EDIT) return@LaunchedEffect
        keyboardController?.hide()
        withFrameNanos { }
        runCatching { containerFocus.requestFocus() }
        val dir = pendingExitMoveDir
        pendingExitMoveDir = null
        phase = TvDeferredInputPhase.BROWSING
        if (dir != null) {
            withFrameNanos { }
            val jumpedNext = dir == FocusDirection.Down &&
                nextFocusRequester != null &&
                runCatching { nextFocusRequester.requestFocus() }.isSuccess
            if (!jumpedNext) {
                runCatching { focusManager.moveFocus(dir) }
            }
        }
    }

    val editingLike = phase != TvDeferredInputPhase.BROWSING
    val highlighted = editingLike || containerFocused
    val isPasswordField = visualTransformation is PasswordVisualTransformation ||
        keyboardOptions.keyboardType == KeyboardType.Password ||
        keyboardOptions.keyboardType == KeyboardType.NumberPassword
    val shape = RoundedCornerShape(cornerRadius)
    val borderColor = when {
        editingLike -> borderEditing
        containerFocused -> borderFocused
        else -> borderDefault
    }
    val hasExternalLabel = !labelInside && !label.isNullOrBlank()
    val effectiveBorderWidth = if (highlighted) borderWidthFocused else borderWidthDefault
    val showBorder = effectiveBorderWidth > 0.dp && borderColor != Color.Transparent
    val containerModifier = (if (hasExternalLabel) Modifier.fillMaxWidth() else modifier)
        .then(if (height != null) Modifier.height(height) else Modifier)
        .clip(shape)
        .background(if (highlighted) containerBgFocused else containerBgDefault)
        .then(
            if (showBorder) {
                Modifier.border(
                    width = effectiveBorderWidth,
                    color = borderColor,
                    shape = shape,
                )
            } else {
                Modifier
            },
        )
        .focusRequester(containerFocus)
        .focusProperties {
            canFocus = tvDeferredContainerCanFocus(phase)
            if (leftFocusTarget != null && tvDeferredContainerUsesLeftRail(phase)) {
                left = leftFocusTarget
            }
        }
        .onFocusChanged { st ->
            containerFocused = st.isFocused
            onFocusChanged?.invoke(st.isFocused)
        }
        .onPreviewKeyEvent { ev ->
            val isConfirm = ev.key == Key.DirectionCenter ||
                ev.key == Key.Enter ||
                ev.key == Key.NumPadEnter
            if (isConfirm && ev.type == KeyEventType.KeyUp && swallowConfirmKeyUp) {
                swallowConfirmKeyUp = false
                return@onPreviewKeyEvent true
            }
            if (phase == TvDeferredInputPhase.BROWSING && ev.type == KeyEventType.KeyDown && isConfirm) {
                swallowConfirmKeyUp = true
                requestEnterEdit()
                true
            } else false
        }
        .onKeyEvent { ev ->
            phase == TvDeferredInputPhase.EDITING &&
                (ev.key == Key.DirectionLeft || ev.key == Key.DirectionRight)
        }
        .pointerInput(Unit) {
            detectTapGestures {
                if (phase == TvDeferredInputPhase.BROWSING) requestEnterEdit()
            }
        }
        .then(
            if (phase == TvDeferredInputPhase.BROWSING) {
                Modifier.semantics(mergeDescendants = true) {
                    if (isPasswordField) password()
                }
            } else {
                Modifier
            },
        )
        .focusable()
        .padding(contentPadding)
        .then(if (fieldTestTag != null) Modifier.testTag(fieldTestTag) else Modifier)

    @Composable
    fun InputRowContent() {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(horizontalSpacing),
        ) {
            leadingContent?.invoke()
            if (phase == TvDeferredInputPhase.BROWSING) {
                val displayText = if (value.isEmpty()) {
                    placeholder.orEmpty()
                } else {
                    visualTransformation.filter(AnnotatedString(value)).text.text
                }
                Text(
                    text = displayText,
                    style = textStyle,
                    color = if (value.isEmpty()) placeholderColor else textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (containerFocused) {
                    Text(
                        text = "确定输入",
                        style = MaterialTheme.typography.labelSmall,
                        color = hintColor,
                    )
                }
            } else {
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
                    keyboardActions = KeyboardActions(
                        onDone = {
                            keyboardActions.onDone?.invoke(this)
                            requestExitEdit()
                        },
                        onGo = {
                            keyboardActions.onGo?.invoke(this)
                            requestExitEdit()
                        },
                        onNext = {
                            keyboardActions.onNext?.invoke(this)
                            requestExitEdit(moveDir = FocusDirection.Down)
                        },
                        onSearch = {
                            keyboardActions.onSearch?.invoke(this)
                            requestExitEdit()
                        },
                        onSend = {
                            keyboardActions.onSend?.invoke(this)
                            requestExitEdit()
                        },
                        onPrevious = {
                            keyboardActions.onPrevious?.invoke(this)
                            requestExitEdit(moveDir = FocusDirection.Up)
                        },
                    ),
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
                        .then(if (isPasswordField) Modifier.semantics { password() } else Modifier)
                        .focusRequester(inputFocus)
                        .onFocusChanged { st ->
                            if (st.isFocused) {
                                if (phase == TvDeferredInputPhase.ENTERING_EDIT) {
                                    phase = TvDeferredInputPhase.EDITING
                                }
                            } else if (phase == TvDeferredInputPhase.EDITING) {
                                phase = TvDeferredInputPhase.BROWSING
                                keyboardController?.hide()
                            }
                        }
                        .onPreviewKeyEvent { ev ->
                            when {
                                ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionCenter -> {
                                    showSoftKeyboard()
                                    true
                                }
                                ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp -> {
                                    requestExitEdit(moveDir = FocusDirection.Up)
                                    true
                                }
                                ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown -> {
                                    requestExitEdit(moveDir = FocusDirection.Down)
                                    true
                                }
                                ev.type == KeyEventType.KeyDown && ev.key == Key.Escape -> {
                                    requestExitEdit()
                                    true
                                }
                                else -> false
                            }
                        },
                )
            }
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
                color = if (highlighted) borderFocused else labelDefaultColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box(
                modifier = containerModifier,
                contentAlignment = Alignment.CenterStart,
            ) {
                InputRowContent()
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
                color = if (highlighted) borderFocused else labelDefaultColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            InputRowContent()
        }
    } else {
        Box(
            modifier = containerModifier,
            contentAlignment = Alignment.CenterStart,
        ) {
            InputRowContent()
        }
    }
}

/** 电视端两段式高对比度单行输入框：浏览态不弹输入法，按确认键/点击后进入编辑态并唤起输入法。 */
@Composable
fun TvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    ArkTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = label,
        labelInside = true,
        placeholder = placeholder,
        textStyle = MaterialTheme.typography.bodyLarge,
        textColor = ArkTextPrimary,
        placeholderColor = ArkHintGrey,
        labelDefaultColor = ArkTextSecondary,
        hintColor = TvFocusAccent,
        cursorColor = TvFocusAccent,
        containerBgDefault = TvCardBg,
        containerBgFocused = TvCardFocusedBg,
        borderDefault = TvCardBorder,
        borderFocused = TvFocusAccent,
        borderWidthDefault = 1.dp,
        borderWidthFocused = 3.dp,
        cornerRadius = 10.dp,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
    )
}

