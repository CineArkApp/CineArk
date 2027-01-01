package app.cineark.tv.feature.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.platform.ArkWindowChrome
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkTextOnGold
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkOnDark
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

internal sealed interface TouchGestureHud {
    data class Level(val isBrightness: Boolean, val fraction: Float) : TouchGestureHud
    data class QuickLabel(val text: String, val icon: ImageVector? = null) : TouchGestureHud
    data class SpeedBoost(val speed: Float) : TouchGestureHud
}

/**
 * 手机/平板触控手势层：
 * - 单击显隐悬浮磨砂胶囊台（锁屏态仅显隐左上角解锁胶囊）
 * - 双击左 30% 快退 10s / 中 40% 播放暂停 / 右 30% 快进 10s
 * - 长按播放中临时 2× 倍速（松手或取消必还原）
 * - 横滑调进度 / 左侧竖滑调亮度 / 右侧竖滑调音量（避开顶部与底部 28dp 系统手势区）
 */
@Composable
internal fun PlayerTouchGestureLayer(
    screenLocked: Boolean,
    isPlaying: Boolean,
    positionMsProvider: () -> Long,
    durationMsProvider: () -> Long,
    windowChrome: ArkWindowChrome,
    onToggleOsd: () -> Unit,
    onTapWhileLocked: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onQuickSeekDelta: (Long) -> Unit,
    onStartSpeedBoost: () -> Float,
    onEndSpeedBoost: () -> Unit,
    onTouchSeekPreview: (identity: PlaybackSeekIdentity?, originMs: Long, targetMs: Long) -> Unit,
    onTouchSeekCommit: (identity: PlaybackSeekIdentity?, targetMs: Long) -> Unit,
    onTouchSeekCancel: (identity: PlaybackSeekIdentity?) -> Unit,
    modifier: Modifier = Modifier,
    playbackIdentity: PlaybackSeekIdentity? = null,
    aspectMode: PlayerAspectMode = PlayerAspectMode.FIT,
    onPinchAspectMode: ((PlayerAspectMode) -> Unit)? = null,
    onCenterGestureHudActiveChange: (Boolean) -> Unit = {},
) {
    val density = LocalDensity.current
    val edgeGuardPx = with(density) { 28.dp.toPx() }
    var activeHud by remember { mutableStateOf<TouchGestureHud?>(null) }
    var transientHudTick by remember { mutableIntStateOf(0) }
    var speedBoostActive by remember { mutableStateOf(false) }
    var seekDragActive by remember { mutableStateOf(false) }
    var pinchActive by remember { mutableStateOf(false) }
    var activeSeekIdentity by remember { mutableStateOf<PlaybackSeekIdentity?>(null) }

    val curLocked by rememberUpdatedState(screenLocked)
    val curAspectMode by rememberUpdatedState(aspectMode)
    val curPinchAspect by rememberUpdatedState(onPinchAspectMode)
    val curPlaying by rememberUpdatedState(isPlaying)
    val curPlaybackIdentity by rememberUpdatedState(playbackIdentity)
    val curPosProvider by rememberUpdatedState(positionMsProvider)
    val curDurProvider by rememberUpdatedState(durationMsProvider)
    val curToggleOsd by rememberUpdatedState(onToggleOsd)
    val curTapLocked by rememberUpdatedState(onTapWhileLocked)
    val curTogglePlay by rememberUpdatedState(onTogglePlayPause)
    val curQuickSeek by rememberUpdatedState(onQuickSeekDelta)
    val curStartBoost by rememberUpdatedState(onStartSpeedBoost)
    val curEndBoost by rememberUpdatedState(onEndSpeedBoost)
    val curSeekPreview by rememberUpdatedState(onTouchSeekPreview)
    val curSeekCommit by rememberUpdatedState(onTouchSeekCommit)
    val curSeekCancel by rememberUpdatedState(onTouchSeekCancel)
    val curCenterHudChange by rememberUpdatedState(onCenterGestureHudActiveChange)
    val isCenterGestureHud = activeHud is TouchGestureHud.Level || activeHud is TouchGestureHud.QuickLabel

    LaunchedEffect(isCenterGestureHud) {
        curCenterHudChange(isCenterGestureHud)
    }

    LaunchedEffect(playbackIdentity) {
        val staleIdentity = activeSeekIdentity
        if (seekDragActive && staleIdentity != playbackIdentity) {
            seekDragActive = false
            activeSeekIdentity = null
            curSeekCancel(staleIdentity)
        }
        if (activeHud is TouchGestureHud.Level) {
            activeHud = null
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (speedBoostActive) {
                speedBoostActive = false
                curEndBoost()
            }
            if (seekDragActive) {
                val staleIdentity = activeSeekIdentity
                seekDragActive = false
                activeSeekIdentity = null
                curSeekCancel(staleIdentity)
            }
            if (activeHud is TouchGestureHud.Level) {
                activeHud = null
            }
            curCenterHudChange(false)
        }
    }

    LaunchedEffect(transientHudTick) {
        if (activeHud is TouchGestureHud.QuickLabel) {
            delay(850)
            if (activeHud is TouchGestureHud.QuickLabel) {
                activeHud = null
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitEachGesture {
                    var cumulativeZoom = 1f
                    var switchedInGesture = false
                    var multiTouchSeen = false
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount >= 2 && !curLocked && !speedBoostActive && curPinchAspect != null) {
                            multiTouchSeen = true
                            pinchActive = true
                            val zoomChange = event.calculateZoom()
                            if (zoomChange.isFinite() && zoomChange > 0f) {
                                cumulativeZoom *= zoomChange
                            }
                            if (!switchedInGesture) {
                                if (cumulativeZoom >= 1.18f && curAspectMode != PlayerAspectMode.ZOOM) {
                                    switchedInGesture = true
                                    curPinchAspect?.invoke(PlayerAspectMode.ZOOM)
                                    activeHud = TouchGestureHud.QuickLabel("画面比例：填满裁切", Icons.Rounded.AspectRatio)
                                    transientHudTick += 1
                                } else if (cumulativeZoom <= 0.84f && curAspectMode != PlayerAspectMode.FIT) {
                                    switchedInGesture = true
                                    curPinchAspect?.invoke(PlayerAspectMode.FIT)
                                    activeHud = TouchGestureHud.QuickLabel("画面比例：适应屏幕", Icons.Rounded.AspectRatio)
                                    transientHudTick += 1
                                }
                            }
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                    if (multiTouchSeen) {
                        pinchActive = false
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        try {
                            tryAwaitRelease()
                        } finally {
                            if (speedBoostActive) {
                                speedBoostActive = false
                                curEndBoost()
                                if (activeHud is TouchGestureHud.SpeedBoost) {
                                    activeHud = null
                                }
                            }
                        }
                    },
                    onTap = {
                        if (curLocked) curTapLocked() else curToggleOsd()
                    },
                    onDoubleTap = { offset ->
                        if (curLocked) {
                            curTapLocked()
                            return@detectTapGestures
                        }
                        when (resolveDoubleTapZone(offset.x, size.width.toFloat())) {
                            TouchDoubleTapZone.REWIND -> {
                                curQuickSeek(-10_000L)
                                activeHud = TouchGestureHud.QuickLabel("-10 秒", Icons.Rounded.Replay10)
                                transientHudTick += 1
                            }
                            TouchDoubleTapZone.FORWARD -> {
                                curQuickSeek(10_000L)
                                activeHud = TouchGestureHud.QuickLabel("+10 秒", Icons.Rounded.Forward10)
                                transientHudTick += 1
                            }
                            TouchDoubleTapZone.PLAY_PAUSE -> {
                                val nextLabel = if (curPlaying) "已暂停" else "继续播放"
                                val nextIcon = if (curPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow
                                curTogglePlay()
                                activeHud = TouchGestureHud.QuickLabel(nextLabel, nextIcon)
                                transientHudTick += 1
                            }
                        }
                    },
                    onLongPress = {
                        if (!curLocked && curPlaying && !speedBoostActive) {
                            val boost = curStartBoost()
                            speedBoostActive = true
                            activeHud = TouchGestureHud.SpeedBoost(boost)
                        }
                    },
                )
            }
            .pointerInput(edgeGuardPx, windowChrome, playbackIdentity) {
                var startX = 0f
                var startY = 0f
                var totalDx = 0f
                var totalDy = 0f
                var axis = TouchDragAxis.NONE
                var originMs = 0L
                var durationMs = 0L
                var latestSeekMs = 0L
                var startLevel = 0.5f
                var dragSeekIdentity: PlaybackSeekIdentity? = null

                try {
                    detectDragGestures(
                    onDragStart = { offset ->
                        startX = offset.x
                        startY = offset.y
                        totalDx = 0f
                        totalDy = 0f
                        axis = TouchDragAxis.NONE
                        dragSeekIdentity = null
                    },
                    onDrag = { change, dragAmount ->
                        if (curLocked || speedBoostActive || pinchActive) return@detectDragGestures
                        totalDx += dragAmount.x
                        totalDy += dragAmount.y
                        if (axis == TouchDragAxis.NONE) {
                            axis = classifyTouchDragGesture(
                                startX = startX,
                                startY = startY,
                                totalDx = totalDx,
                                totalDy = totalDy,
                                widthPx = size.width.toFloat(),
                                heightPx = size.height.toFloat(),
                                touchSlopPx = viewConfiguration.touchSlop,
                                edgeGuardPx = edgeGuardPx,
                            )
                            when (axis) {
                                TouchDragAxis.SEEK -> {
                                    val candidateDurationMs = curDurProvider().coerceAtLeast(0L)
                                    val candidateIdentity = curPlaybackIdentity
                                    if (candidateDurationMs <= 0L || candidateIdentity == null) {
                                        axis = TouchDragAxis.NONE
                                    } else {
                                        originMs = curPosProvider().coerceAtLeast(0L)
                                        durationMs = candidateDurationMs
                                        latestSeekMs = originMs
                                        dragSeekIdentity = candidateIdentity
                                        activeSeekIdentity = candidateIdentity
                                        seekDragActive = true
                                    }
                                }
                                TouchDragAxis.BRIGHTNESS -> {
                                    startLevel = windowChrome.getBrightness()
                                }
                                TouchDragAxis.VOLUME -> {
                                    startLevel = windowChrome.getVolume()
                                }
                                TouchDragAxis.NONE -> Unit
                            }
                        }
                        when (axis) {
                            TouchDragAxis.SEEK -> {
                                change.consume()
                                latestSeekMs = computeTouchSeekTargetMs(
                                    originMs = originMs,
                                    durationMs = durationMs,
                                    deltaX = totalDx,
                                    widthPx = size.width.toFloat(),
                                )
                                curSeekPreview(dragSeekIdentity, originMs, latestSeekMs)
                            }
                            TouchDragAxis.BRIGHTNESS -> {
                                change.consume()
                                val delta = computeTouchVerticalNormalizedDelta(totalDy, size.height.toFloat())
                                val next = applyClampedNormalizedLevel(startLevel, delta, minLevel = 0.01f, maxLevel = 1f)
                                windowChrome.setBrightness(next)
                                activeHud = TouchGestureHud.Level(isBrightness = true, fraction = next)
                            }
                            TouchDragAxis.VOLUME -> {
                                change.consume()
                                val delta = computeTouchVerticalNormalizedDelta(totalDy, size.height.toFloat())
                                val next = applyClampedNormalizedLevel(startLevel, delta, minLevel = 0f, maxLevel = 1f)
                                windowChrome.setVolume(next)
                                activeHud = TouchGestureHud.Level(isBrightness = false, fraction = next)
                            }
                            TouchDragAxis.NONE -> Unit
                        }
                    },
                    onDragEnd = {
                        when (axis) {
                            TouchDragAxis.SEEK -> {
                                seekDragActive = false
                                val committedIdentity = dragSeekIdentity
                                activeSeekIdentity = null
                                dragSeekIdentity = null
                                curSeekCommit(committedIdentity, latestSeekMs)
                            }
                            TouchDragAxis.BRIGHTNESS, TouchDragAxis.VOLUME -> {
                                if (activeHud is TouchGestureHud.Level) activeHud = null
                            }
                            TouchDragAxis.NONE -> Unit
                        }
                        axis = TouchDragAxis.NONE
                    },
                    onDragCancel = {
                        when (axis) {
                            TouchDragAxis.SEEK -> {
                                seekDragActive = false
                                val cancelledIdentity = dragSeekIdentity
                                activeSeekIdentity = null
                                dragSeekIdentity = null
                                curSeekCancel(cancelledIdentity)
                            }
                            TouchDragAxis.BRIGHTNESS, TouchDragAxis.VOLUME -> {
                                if (activeHud is TouchGestureHud.Level) activeHud = null
                            }
                            TouchDragAxis.NONE -> Unit
                        }
                        axis = TouchDragAxis.NONE
                    },
                    )
                } finally {
                    if (activeHud is TouchGestureHud.Level) {
                        activeHud = null
                    }
                }
            },
    ) {
        val hud = activeHud
        AnimatedVisibility(
            visible = hud is TouchGestureHud.SpeedBoost,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(top = 18.dp),
        ) {
            val sp = (hud as? TouchGestureHud.SpeedBoost)?.speed ?: 2.0f
            Row(
                modifier = Modifier
                    .clip(MobilePillShape)
                    .background(MobilePlayGoldBrush)
                    .border(1.dp, Color.White.copy(alpha = 0.45f), MobilePillShape)
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Speed,
                    contentDescription = null,
                    tint = ArkTextOnGold,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "${formatSpeedLabel(sp)} 倍速播放中",
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                    fontWeight = FontWeight.Bold,
                    color = ArkTextOnGold,
                )
            }
        }
        AnimatedVisibility(
            visible = hud is TouchGestureHud.Level,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            val lvl = hud as? TouchGestureHud.Level
            if (lvl != null) {
                val icon = when {
                    lvl.isBrightness -> Icons.Rounded.BrightnessHigh
                    lvl.fraction <= 0.01f -> Icons.AutoMirrored.Rounded.VolumeOff
                    else -> Icons.AutoMirrored.Rounded.VolumeUp
                }
                Row(
                    modifier = Modifier
                        .clip(MobileHudShape)
                        .background(MobileCapsuleGlassBrush)
                        .border(1.dp, MobileCapsuleBorderBrush, MobileHudShape)
                        .padding(horizontal = 22.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = CineArkGoldLight,
                        modifier = Modifier.size(26.dp),
                    )
                    Box(
                        modifier = Modifier
                            .width(148.dp)
                            .height(7.dp)
                            .clip(MobileTrackShape)
                            .background(CineArkOnDark.copy(alpha = 0.24f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(lvl.fraction.coerceIn(0f, 1f))
                                .fillMaxHeight()
                                .background(MobileProgressFillBrush),
                        )
                    }
                    Text(
                        text = "${(lvl.fraction * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 14.sp,
                            fontFeatureSettings = "tnum",
                        ),
                        fontWeight = FontWeight.SemiBold,
                        color = ArkTextPrimary,
                    )
                }
            }
        }
        AnimatedVisibility(
            visible = hud is TouchGestureHud.QuickLabel,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            val lbl = hud as? TouchGestureHud.QuickLabel
            if (lbl != null) {
                Row(
                    modifier = Modifier
                        .clip(MobilePillShape)
                        .background(MobileCapsuleGlassBrush)
                        .border(1.dp, MobileCapsuleBorderBrush, MobilePillShape)
                        .padding(horizontal = 22.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (lbl.icon != null) {
                        Icon(
                            imageVector = lbl.icon,
                            contentDescription = null,
                            tint = CineArkGoldLight,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Text(
                        text = lbl.text,
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                }
            }
        }
    }
}

/** 方案 B 锁屏防误触悬浮胶囊：左上角磨砂金边胶囊，大热区易点且不遮画面中央。 */
@Composable
internal fun MobilePlayerLockOverlay(
    visible: Boolean,
    onUnlock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Start + WindowInsetsSides.Top))
                .padding(start = 18.dp, top = 16.dp)
                .heightIn(min = 44.dp)
                .clip(MobilePillShape)
                .background(MobileCapsuleGlassBrush)
                .border(1.dp, ArkAccentGold.copy(alpha = 0.78f), MobilePillShape)
                .arkInteractive(onClick = onUnlock)
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = "点击解锁屏幕",
                tint = CineArkGoldLight,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = "已锁屏 · 点击解锁",
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                fontWeight = FontWeight.SemiBold,
                color = CineArkGoldLight,
                maxLines = 1,
            )
        }
    }
}

