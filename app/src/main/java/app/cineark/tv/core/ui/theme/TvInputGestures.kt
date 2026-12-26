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
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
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

/**
 * TV 遥控器长按方向键平滑节流器：
 * - 单次点按（repeatCount == 0）始终 0ms 放行，绝不拖慢手动连点；
 * - 长按连发（repeatCount > 0）按 repeatIntervalMs（默认 115ms ≈ 8.7 张/秒）稳步步进，
 *   确保每张经过的卡片都能完整呈现白框、放大、光晕与左枢轴平滑滑入动画，彻底消除 50ms 硬件连发掉帧感。
 */
internal class DpadRepeatThrottler(private val repeatIntervalMs: Long = 130L) {
    private var lastAcceptedKey: Int = -1
    private var lastAcceptedTimeMs: Long = 0L

    fun shouldConsumeRepeat(keyCode: Int, isKeyDown: Boolean, repeatCount: Int, nowMs: Long): Boolean {
        if (!isKeyDown) {
            if (keyCode == lastAcceptedKey) {
                lastAcceptedKey = -1
                lastAcceptedTimeMs = 0L
            }
            return false
        }
        if (repeatCount <= 0 || keyCode != lastAcceptedKey) {
            lastAcceptedKey = keyCode
            lastAcceptedTimeMs = nowMs
            return false
        }
        return if (nowMs - lastAcceptedTimeMs < repeatIntervalMs) {
            true
        } else {
            lastAcceptedTimeMs = nowMs
            false
        }
    }
}

/** 横向卡片行挂载：仅对长按左右连发（repeatCount > 0）做 130ms 节流，单点 0ms 瞬响。 */
@Composable
fun Modifier.arkHorizontalKeyThrottle(repeatIntervalMs: Long = 130L): Modifier {
    if (LocalArkUiProfile.current.inputMode != ArkInputMode.DPAD) return this
    val throttler = remember(repeatIntervalMs) { DpadRepeatThrottler(repeatIntervalMs) }
    return this.onPreviewKeyEvent { ev ->
        val k = ev.key
        if (k != Key.DirectionLeft && k != Key.DirectionRight) return@onPreviewKeyEvent false
        val native = ev.nativeKeyEvent
        val isDown = ev.type == KeyEventType.KeyDown
        val now = native.eventTime.takeIf { it > 0L } ?: SystemClock.uptimeMillis()
        throttler.shouldConsumeRepeat(
            keyCode = native.keyCode,
            isKeyDown = isDown,
            repeatCount = native.repeatCount,
            nowMs = now,
        )
    }
}

/** 纵向页面根容器挂载：共享单一节流器按 225ms 步进长按上下连发（repeatCount > 0），单点 0ms 瞬响，确保每行枢轴弹簧完整落定。 */
@Composable
fun Modifier.arkVerticalKeyThrottle(
    repeatIntervalMs: Long = 225L,
    enabled: () -> Boolean = { true },
): Modifier {
    if (LocalArkUiProfile.current.inputMode != ArkInputMode.DPAD) return this
    val throttler = remember(repeatIntervalMs) { DpadRepeatThrottler(repeatIntervalMs) }
    val currentEnabled by rememberUpdatedState(enabled)
    return this.onPreviewKeyEvent { ev ->
        val k = ev.key
        if (k != Key.DirectionUp && k != Key.DirectionDown) return@onPreviewKeyEvent false
        val native = ev.nativeKeyEvent
        val isDown = ev.type == KeyEventType.KeyDown
        val now = native.eventTime.takeIf { it > 0L } ?: SystemClock.uptimeMillis()
        val consumed = throttler.shouldConsumeRepeat(
            keyCode = native.keyCode,
            isKeyDown = isDown,
            repeatCount = native.repeatCount,
            nowMs = now,
        )
        if (!isDown || !currentEnabled()) false else consumed
    }
}

/** TV 遥控器 OK/Enter 键长按检测动作。 */
internal enum class TvLongPressAction { NONE, CONSUME, CLICK, LONG_CLICK }

/**
 * 全局按键防误确认守卫（可单元测试）：
 * 长按触发弹出菜单并抢焦后，物理遥控器的残余连发 KeyDown 与松手 KeyUp 会直接落到新菜单首项，
 * 导致「按出来选项，松开马上就确认」。
 * 在调用 onLongClick 前调用 [suppressUntilKeyUp]，由 Activity.dispatchKeyEvent 吞掉同键的残余连发与松手事件。
 */
internal class TvLongPressKeyGuard(private val safetyTimeoutMs: Long = 10_000L) {
    private var suppressedKeyCode: Int? = null
    private var suppressedAtMs: Long = 0L

    fun suppressUntilKeyUp(keyCode: Int, nowMs: Long) {
        suppressedKeyCode = keyCode
        suppressedAtMs = nowMs
    }

    fun shouldSwallowKeyEvent(
        keyCode: Int,
        isKeyDown: Boolean,
        isKeyUp: Boolean,
        repeatCount: Int,
        nowMs: Long,
    ): Boolean {
        val target = suppressedKeyCode ?: return false
        if (nowMs - suppressedAtMs > safetyTimeoutMs) {
            clear()
            return false
        }
        if (keyCode != target) return false
        return when {
            isKeyDown && repeatCount > 0 -> true
            isKeyUp -> {
                clear()
                true
            }
            isKeyDown && repeatCount == 0 -> {
                clear()
                false
            }
            else -> false
        }
    }

    fun clear() {
        suppressedKeyCode = null
        suppressedAtMs = 0L
    }
}

internal object GlobalTvLongPressKeyGuard {
    val guard = TvLongPressKeyGuard()
}

/**
 * 纯逻辑 TV OK 长按状态机（可单元测试）：
 * - 短按（KeyDown → KeyUp 且未超时）→ CLICK；
 * - 长按（定时器触发或硬件 isLongPress 标志置位）→ LONG_CLICK，并在随后的 KeyUp 中返回 CONSUME 吞掉误触发短按；
 * - 失焦/销毁时调用 onCancel() 防止延迟回调误弹菜单。
 */
internal class TvOkLongPressController(private val longPressTimeoutMs: Long = 480L) {
    private var active = false
    private var longPressTriggered = false
    private var downAtMs = 0L

    fun onKeyDown(repeatCount: Int, isLongPressFlag: Boolean, nowMs: Long): TvLongPressAction {
        if (repeatCount == 0) {
            active = true
            longPressTriggered = false
            downAtMs = nowMs
            return if (isLongPressFlag) {
                longPressTriggered = true
                TvLongPressAction.LONG_CLICK
            } else {
                TvLongPressAction.CONSUME
            }
        }
        if (!active) return TvLongPressAction.CONSUME
        if (!longPressTriggered && (isLongPressFlag || (nowMs - downAtMs) >= longPressTimeoutMs)) {
            longPressTriggered = true
            return TvLongPressAction.LONG_CLICK
        }
        return TvLongPressAction.CONSUME
    }

    fun onTimerElapsed(): Boolean {
        if (!active || longPressTriggered) return false
        longPressTriggered = true
        return true
    }

    fun onKeyUp(): TvLongPressAction {
        if (!active) return TvLongPressAction.NONE
        val wasLong = longPressTriggered
        active = false
        longPressTriggered = false
        return if (wasLong) TvLongPressAction.CONSUME else TvLongPressAction.CLICK
    }

    fun onCancel() {
        active = false
        longPressTriggered = false
        downAtMs = 0L
    }
}

/**
 * 兼容 TV 遥控器物理 OK/Enter 长按与 Menu 键的点击修饰符。
 * 解决 Compose 1.7.5 combinedClickable 仅对触屏长按生效、TV 遥控器长按无响应的问题。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.tvClickable(
    enabled: Boolean = true,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    longPressTimeoutMs: Long = 480L,
    onLongClickLabel: String? = null,
): Modifier {
    if (onLongClick == null) {
        return this.clickable(
            enabled = enabled,
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick,
        )
    }
    val scope = rememberCoroutineScope()
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnLongClick by rememberUpdatedState(onLongClick)
    val controller = remember(longPressTimeoutMs) { TvOkLongPressController(longPressTimeoutMs) }
    var timerJob by remember { mutableStateOf<Job?>(null) }
    var activeNativeKeyCode by remember { mutableStateOf<Int?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            timerJob?.cancel()
            timerJob = null
            activeNativeKeyCode = null
            controller.onCancel()
        }
    }

    return this
        .onFocusChanged { fs ->
            if (!fs.isFocused && !fs.hasFocus) {
                timerJob?.cancel()
                timerJob = null
                activeNativeKeyCode = null
                controller.onCancel()
            }
        }
        .onPreviewKeyEvent { ev ->
            if (!enabled) return@onPreviewKeyEvent false
            if (ev.type == KeyEventType.KeyDown && ev.key == Key.Menu && ev.nativeKeyEvent.repeatCount == 0) {
                timerJob?.cancel()
                timerJob = null
                activeNativeKeyCode = null
                controller.onCancel()
                currentOnLongClick()
                return@onPreviewKeyEvent true
            }
            val isOkKey = ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter
            if (!isOkKey) return@onPreviewKeyEvent false
            when (ev.type) {
                KeyEventType.KeyDown -> {
                    val nativeKeyCode = ev.nativeKeyEvent.keyCode
                    if (ev.nativeKeyEvent.repeatCount == 0) {
                        activeNativeKeyCode = nativeKeyCode
                    }
                    val now = ev.nativeKeyEvent.eventTime.takeIf { it > 0L } ?: SystemClock.uptimeMillis()
                    when (controller.onKeyDown(ev.nativeKeyEvent.repeatCount, ev.nativeKeyEvent.isLongPress, now)) {
                        TvLongPressAction.LONG_CLICK -> {
                            timerJob?.cancel()
                            timerJob = null
                            GlobalTvLongPressKeyGuard.guard.suppressUntilKeyUp(
                                activeNativeKeyCode ?: nativeKeyCode,
                                SystemClock.uptimeMillis(),
                            )
                            activeNativeKeyCode = null
                            currentOnLongClick()
                            true
                        }
                        TvLongPressAction.CONSUME -> {
                            if (ev.nativeKeyEvent.repeatCount == 0) {
                                timerJob?.cancel()
                                timerJob = scope.launch {
                                    delay(longPressTimeoutMs)
                                    if (controller.onTimerElapsed()) {
                                        GlobalTvLongPressKeyGuard.guard.suppressUntilKeyUp(
                                            activeNativeKeyCode ?: android.view.KeyEvent.KEYCODE_DPAD_CENTER,
                                            SystemClock.uptimeMillis(),
                                        )
                                        activeNativeKeyCode = null
                                        currentOnLongClick()
                                    }
                                }
                            }
                            true
                        }
                        else -> false
                    }
                }
                KeyEventType.KeyUp -> {
                    timerJob?.cancel()
                    timerJob = null
                    activeNativeKeyCode = null
                    when (controller.onKeyUp()) {
                        TvLongPressAction.CLICK -> {
                            currentOnClick()
                            true
                        }
                        TvLongPressAction.CONSUME -> true
                        else -> false
                    }
                }
                else -> false
            }
        }
        .combinedClickable(
            enabled = enabled,
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick,
            onLongClick = onLongClick,
            onLongClickLabel = onLongClickLabel,
        )
}


