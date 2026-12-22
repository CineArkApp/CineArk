package app.cineark.tv.feature.player

import app.cineark.tv.core.ui.adaptive.ArkFormFactor
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import kotlin.math.abs

/**
 * 播放页外壳模式（按形态选择遥控器壳 / 手机触控壳 / 桌面键鼠壳）。
 */
internal enum class PlayerChromeMode {
    TV_DPAD,
    MOBILE_TOUCH,
    DESKTOP_POINTER,
}

internal fun resolvePlayerChromeMode(profile: ArkUiProfile): PlayerChromeMode = when {
    profile.isTv -> PlayerChromeMode.TV_DPAD
    profile.formFactor == ArkFormFactor.DESKTOP -> PlayerChromeMode.DESKTOP_POINTER
    else -> PlayerChromeMode.MOBILE_TOUCH
}

/** 触屏双击分区：左 30% 快退、中间 40% 播放/暂停、右 30% 快进。 */
internal enum class TouchDoubleTapZone { REWIND, PLAY_PAUSE, FORWARD }

internal fun resolveDoubleTapZone(tapX: Float, widthPx: Float): TouchDoubleTapZone {
    if (widthPx <= 0f) return TouchDoubleTapZone.PLAY_PAUSE
    val ratio = (tapX / widthPx).coerceIn(0f, 1f)
    return when {
        ratio < 0.30f -> TouchDoubleTapZone.REWIND
        ratio > 0.70f -> TouchDoubleTapZone.FORWARD
        else -> TouchDoubleTapZone.PLAY_PAUSE
    }
}

/** 触屏拖动轴向分类。 */
internal enum class TouchDragAxis { NONE, SEEK, BRIGHTNESS, VOLUME }

internal fun classifyTouchDragGesture(
    startX: Float,
    startY: Float,
    totalDx: Float,
    totalDy: Float,
    widthPx: Float,
    heightPx: Float,
    touchSlopPx: Float,
    edgeGuardPx: Float,
): TouchDragAxis {
    if (widthPx <= 0f || heightPx <= 0f) return TouchDragAxis.NONE
    if (startY < edgeGuardPx || startY > (heightPx - edgeGuardPx)) return TouchDragAxis.NONE
    if (maxOf(abs(totalDx), abs(totalDy)) < touchSlopPx) return TouchDragAxis.NONE
    return when {
        abs(totalDx) >= abs(totalDy) * 1.15f -> TouchDragAxis.SEEK
        startX < widthPx * 0.5f -> TouchDragAxis.BRIGHTNESS
        else -> TouchDragAxis.VOLUME
    }
}

/** 横向滑动调进度目标毫秒计算（全屏横滑对应 60s~180s 或视频总长）。 */
internal fun computeTouchSeekTargetMs(
    originMs: Long,
    durationMs: Long,
    deltaX: Float,
    widthPx: Float,
): Long {
    if (durationMs <= 0L || widthPx <= 0f) return originMs.coerceAtLeast(0L)
    val fullWidthSpanMs = (durationMs / 6L).coerceIn(60_000L, 180_000L).coerceAtMost(durationMs)
    val deltaMs = ((deltaX / widthPx).toDouble() * fullWidthSpanMs).toLong()
    return (originMs + deltaMs).coerceIn(0L, durationMs)
}

/** 纵向滑动归一化增量（上滑为正、下滑为负）。 */
internal fun computeTouchVerticalNormalizedDelta(deltaY: Float, heightPx: Float): Float {
    if (heightPx <= 0f) return 0f
    return -deltaY / (heightPx * 0.65f)
}

internal fun applyClampedNormalizedLevel(
    startLevel: Float,
    delta: Float,
    minLevel: Float = 0.01f,
    maxLevel: Float = 1.0f,
): Float = (startLevel + delta).coerceIn(minLevel, maxLevel)

/** 长按 2× 倍速播放（若当前倍速已 >= 2× 则保持原倍速）。 */
internal fun resolveTouchLongPressBoostSpeed(
    currentSpeed: Float,
    boostSpeed: Float = 2.0f,
): Float = maxOf(boostSpeed, currentSpeed)

/** 进度条直接点击/拖动定位毫秒计算。 */
internal fun resolveTouchScrubTargetMs(
    touchX: Float,
    trackWidthPx: Float,
    durationMs: Long,
): Long {
    if (durationMs <= 0L || trackWidthPx <= 0f) return 0L
    val frac = (touchX / trackWidthPx).coerceIn(0f, 1f)
    return (frac.toDouble() * durationMs).toLong().coerceIn(0L, durationMs)
}

/** 手动旋转切换目标方向（当前横屏切竖屏，当前竖屏切横屏）。 */
internal fun resolveNextPlayerLandscapeTarget(currentlyLandscape: Boolean): Boolean =
    !currentlyLandscape
