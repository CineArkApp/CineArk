package app.cineark.tv.feature.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.VideoSettings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.danmaku.DanmakuCandidateAnime
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.platform.ArkWindowChrome
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkErrorSoft
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkInfoSoft
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkSuccessSoft
import app.cineark.tv.core.ui.theme.CineArkSurfaceElevated
import app.cineark.tv.core.ui.theme.CineArkWarning
import app.cineark.tv.core.ui.theme.CineArkWarningSoft
import app.cineark.tv.feature.intro.IntroKind
import app.cineark.tv.feature.intro.IntroSegment
import app.cineark.tv.feature.server.MediaVersion
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val MobilePillShape = RoundedCornerShape(percent = 50)
private val MobileTopCapsuleShape = RoundedCornerShape(26.dp)
private val MobileConsoleShapeLand = RoundedCornerShape(24.dp)
private val MobileConsoleShapePort = RoundedCornerShape(22.dp)
private val MobileHudShape = RoundedCornerShape(18.dp)
private val MobileBadgeShape = RoundedCornerShape(5.dp)
private val MobileTrackShape = RoundedCornerShape(99.dp)
private val MobileSheetSideShape = RoundedCornerShape(24.dp)
private val MobileSheetBottomShape = RoundedCornerShape(26.dp)
private val MobileSheetRowShape = RoundedCornerShape(14.dp)
private val MobileSheetTabBarShape = RoundedCornerShape(14.dp)
private val MobileSheetTabShape = RoundedCornerShape(10.dp)
private val MobileDmFontSteps = listOf("小", "标准", "大")
private val MobileDmSpeedSteps = listOf("0.75×", "1×", "1.25×", "1.5×")
private val MobileDmAreaSteps = listOf("1/4 屏", "半屏", "3/4 屏", "全屏")
private val MobileSubSizeSteps = listOf("小", "标准", "大", "特大")

private val MobileTopScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to Color(0xFF05070B).copy(alpha = 0.62f),
        0.65f to Color(0xFF05070B).copy(alpha = 0.20f),
        1.0f to Color.Transparent,
    ),
)
private val MobileBottomScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to Color.Transparent,
        0.48f to Color(0xFF05070B).copy(alpha = 0.34f),
        1.0f to Color(0xFF05070B).copy(alpha = 0.72f),
    ),
)
private val MobileCapsuleGlassBrush = Brush.verticalGradient(
    listOf(Color(0xFF1C2130).copy(alpha = 0.88f), Color(0xFF0E111A).copy(alpha = 0.93f)),
)
private val MobileConsoleGlassBrush = Brush.verticalGradient(
    listOf(Color(0xFF1D2231).copy(alpha = 0.89f), Color(0xFF0D1018).copy(alpha = 0.95f)),
)
private val MobileCapsuleBorderBrush = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.25f), Color.White.copy(alpha = 0.10f)),
)
private val MobileProgressFillBrush = Brush.horizontalGradient(
    listOf(CineArkPrimary, CineArkGoldLight),
)
private val MobilePlayGoldBrush = Brush.linearGradient(
    listOf(CineArkGoldLight, CineArkPrimary),
)
private val MobileSheetGlassBrush = Brush.verticalGradient(
    listOf(CineArkSurfaceElevated.copy(alpha = 0.96f), CineArkBg.copy(alpha = 0.98f)),
)

private sealed interface TouchGestureHud {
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
    onTouchSeekPreview: (originMs: Long, targetMs: Long) -> Unit,
    onTouchSeekCommit: (targetMs: Long) -> Unit,
    onTouchSeekCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val edgeGuardPx = with(density) { 28.dp.toPx() }
    var activeHud by remember { mutableStateOf<TouchGestureHud?>(null) }
    var transientHudTick by remember { mutableIntStateOf(0) }
    var speedBoostActive by remember { mutableStateOf(false) }
    var seekDragActive by remember { mutableStateOf(false) }

    val curLocked by rememberUpdatedState(screenLocked)
    val curPlaying by rememberUpdatedState(isPlaying)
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

    DisposableEffect(Unit) {
        onDispose {
            if (speedBoostActive) {
                speedBoostActive = false
                curEndBoost()
            }
            if (seekDragActive) {
                seekDragActive = false
                curSeekCancel()
            }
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
            .pointerInput(edgeGuardPx, windowChrome) {
                var startX = 0f
                var startY = 0f
                var totalDx = 0f
                var totalDy = 0f
                var axis = TouchDragAxis.NONE
                var originMs = 0L
                var durationMs = 0L
                var latestSeekMs = 0L
                var startLevel = 0.5f

                detectDragGestures(
                    onDragStart = { offset ->
                        startX = offset.x
                        startY = offset.y
                        totalDx = 0f
                        totalDy = 0f
                        axis = TouchDragAxis.NONE
                    },
                    onDrag = { change, dragAmount ->
                        if (curLocked || speedBoostActive) return@detectDragGestures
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
                                    originMs = curPosProvider().coerceAtLeast(0L)
                                    durationMs = curDurProvider().coerceAtLeast(0L)
                                    latestSeekMs = originMs
                                    seekDragActive = true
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
                                curSeekPreview(originMs, latestSeekMs)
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
                                curSeekCommit(latestSeekMs)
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
                                curSeekCancel()
                            }
                            TouchDragAxis.BRIGHTNESS, TouchDragAxis.VOLUME -> {
                                if (activeHud is TouchGestureHud.Level) activeHud = null
                            }
                            TouchDragAxis.NONE -> Unit
                        }
                        axis = TouchDragAxis.NONE
                    },
                )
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
                    tint = ArkFocusText,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "${formatSpeedLabel(sp)} 倍速播放中",
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                    fontWeight = FontWeight.Bold,
                    color = ArkFocusText,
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

/**
 * 方案 B（悬浮磨砂胶囊台）手机/平板触控播控外壳：
 * - 顶部左右双悬浮磨砂胶囊：左侧「返回 + 标题/规格徽章/结束时间」，右侧「信息 + 锁屏 + 更多」工具舱；
 * - 中央播放态零遮挡，仅暂停且非拖动时浮现 72dp 琥珀金边磨砂播放圆钮；
 * - 底部独立悬空磨砂胶囊台：自适应粗细进度条（36dp 大热区）+ 清晰触控播控键 + 实体磨砂功能胶囊（选集/倍速/字幕/音轨/更多/旋屏）。
 */
@Composable
internal fun MobilePlayerOsdOverlay(
    session: PlayerSession,
    title: String,
    controller: PlayerController,
    isLandscape: Boolean,
    showInfoHud: Boolean,
    markIntroOnBar: Boolean,
    hasEpisodes: Boolean,
    hasNextEpisode: Boolean,
    activeIntroPrompt: IntroSegment?,
    onUserInteraction: () -> Unit,
    onScrubStateChange: (Boolean) -> Unit,
    onExitPlayer: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onQuickSeekDelta: (Long) -> Unit,
    onNextEpisode: () -> Unit,
    onOpenEpisodes: () -> Unit,
    onSkipIntro: (IntroSegment) -> Unit,
    onOpenPanelTab: (OsdPanel, PlaybackSubPanel?) -> Unit,
    onToggleInfoHud: () -> Unit,
    onLockScreen: () -> Unit,
    onToggleOrientation: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val player = controller.player
    val tracksRev = controller.tracksRevision
    val speed = controller.playbackSpeed
    val stats = controller.mediaStats
    val isPlaying = controller.playWhenReady && controller.playerError == null
    val hasActiveSub = remember(tracksRev, controller) { controller.selectedSubtitleTrackIndex() != null }
    val isNonDefaultSpeed = abs(speed - 1f) > 0.02f

    val timeSnapshot by produceState(initialValue = Triple(0L, 0L, 0L), player) {
        if (player == null) return@produceState
        while (true) {
            value = Triple(
                player.currentPosition.coerceAtLeast(0L),
                player.duration.coerceAtLeast(0L),
                player.bufferedPosition.coerceAtLeast(0L),
            )
            delay(400)
        }
    }
    var scrubbingPosMs by remember { mutableStateOf<Long?>(null) }
    var trackWidthPx by remember { mutableFloatStateOf(0f) }
    var scrubLastPosMs by remember { mutableLongStateOf(0L) }

    val displayPos = scrubbingPosMs ?: timeSnapshot.first
    val duration = timeSnapshot.second
    val bufferedPos = timeSnapshot.third
    val remainMs = (duration - displayPos).coerceAtLeast(0L)
    val outerHPad = if (isLandscape) 18.dp else 12.dp

    val curDuration by rememberUpdatedState(duration)
    val curPlayer by rememberUpdatedState(player)
    val curOnUserInteraction by rememberUpdatedState(onUserInteraction)
    val curOnScrubStateChange by rememberUpdatedState(onScrubStateChange)

    DisposableEffect(Unit) {
        onDispose {
            if (scrubbingPosMs != null) {
                scrubbingPosMs = null
                curOnScrubStateChange(false)
            }
        }
    }

    val badges = remember(stats, session.item) {
        buildList {
            val res = when {
                stats.videoHeight >= 2000 -> "4K"
                stats.videoHeight >= 1000 -> "1080p"
                stats.videoHeight >= 700 -> "720p"
                !session.item.resolution.isNullOrBlank() -> session.item.resolution
                else -> null
            }
            res?.let(::add)
            session.item.videoRange?.takeIf { it.isNotBlank() }?.let(::add)
        }
    }
    val audioBrief = remember(stats, session.item) {
        listOfNotNull(stats.audioCodec, formatChannelLayout(stats.audioChannels))
            .joinToString(" ")
            .takeIf { it.isNotBlank() }
            ?: session.item.audioSummary?.takeIf { it.isNotBlank() }
    }
    val remainBucket = if (duration > 0L && displayPos < duration) remainMs / 30_000L else -1L
    val endTimeLabel = remember(remainBucket, speed) {
        if (remainBucket < 0L) null
        else {
            val realRemainMs = (remainMs.toDouble() / speed.coerceAtLeast(0.25f)).toLong()
            val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
            "${fmt.format(Date(System.currentTimeMillis() + realRemainMs))} 结束"
        }
    }
    val metaLine = remember(audioBrief, endTimeLabel) {
        listOfNotNull(audioBrief, endTimeLabel).joinToString(" · ")
    }

    Box(modifier = modifier.fillMaxSize()) {
        // 顶部柔和暗场渐晕 + 左右双悬浮磨砂胶囊
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(MobileTopScrimBrush)
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                .padding(horizontal = outerHPad)
                .padding(top = if (isLandscape) 14.dp else 10.dp, bottom = 14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 12.dp else 8.dp),
            ) {
                // 左侧悬浮标题胶囊（横屏限宽自适应内容，竖屏占满剩余空间）
                Box(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier
                            .then(if (isLandscape) Modifier.widthIn(max = 520.dp) else Modifier.fillMaxWidth())
                            .heightIn(min = if (isLandscape) 52.dp else 46.dp)
                            .clip(MobileTopCapsuleShape)
                            .background(MobileCapsuleGlassBrush)
                            .border(1.dp, MobileCapsuleBorderBrush, MobileTopCapsuleShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onUserInteraction,
                            )
                            .padding(
                                start = if (isLandscape) 5.dp else 4.dp,
                                end = if (isLandscape) 16.dp else 12.dp,
                                top = 4.dp,
                                bottom = 4.dp,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 8.dp else 6.dp),
                    ) {
                        MobileChromeIcon(
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "退出播放",
                            sizeDp = if (isLandscape) 42 else 38,
                            iconSizeDp = if (isLandscape) 24 else 22,
                            onClick = onExitPlayer,
                        )
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(if (isLandscape) 22.dp else 18.dp)
                                .background(CineArkGlassBorder),
                        )
                        Column(
                            modifier = Modifier.weight(1f, fill = !isLandscape),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = title.ifBlank { "正在播放" },
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = if (isLandscape) 16.5.sp else 15.sp,
                                    lineHeight = if (isLandscape) 21.sp else 19.sp,
                                ),
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (badges.isNotEmpty() || metaLine.isNotBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    badges.forEach { b ->
                                        Box(
                                            Modifier
                                                .clip(MobileBadgeShape)
                                                .background(CineArkPrimary.copy(alpha = 0.17f))
                                                .border(0.8.dp, CineArkPrimary.copy(alpha = 0.40f), MobileBadgeShape)
                                                .padding(horizontal = 6.dp, vertical = 1.5.dp),
                                        ) {
                                            Text(
                                                text = b,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = if (isLandscape) 11.sp else 10.5.sp,
                                                    lineHeight = 13.sp,
                                                ),
                                                fontWeight = FontWeight.Bold,
                                                color = CineArkGoldLight,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                    if (metaLine.isNotBlank()) {
                                        Text(
                                            text = metaLine,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = if (isLandscape) 12.sp else 11.5.sp,
                                                lineHeight = 15.sp,
                                            ),
                                            color = Color.White.copy(alpha = 0.78f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 右侧悬浮磨砂工具胶囊（播放信息 / 锁屏 / 更多）
                Row(
                    modifier = Modifier
                        .height(if (isLandscape) 52.dp else 46.dp)
                        .clip(MobilePillShape)
                        .background(MobileCapsuleGlassBrush)
                        .border(1.dp, MobileCapsuleBorderBrush, MobilePillShape)
                        .padding(horizontal = if (isLandscape) 5.dp else 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 2.dp else 1.dp),
                ) {
                    MobileChromeIcon(
                        icon = Icons.Rounded.Info,
                        contentDescription = "播放信息与详情",
                        tint = if (showInfoHud) CineArkGoldLight else Color.White.copy(alpha = 0.94f),
                        active = showInfoHud,
                        sizeDp = if (isLandscape) 42 else 38,
                        iconSizeDp = if (isLandscape) 22 else 20,
                        onClick = { onToggleInfoHud(); onUserInteraction() },
                    )
                    MobileChromeIcon(
                        icon = Icons.Rounded.LockOpen,
                        contentDescription = "锁定屏幕",
                        sizeDp = if (isLandscape) 42 else 38,
                        iconSizeDp = if (isLandscape) 22 else 20,
                        onClick = onLockScreen,
                    )
                    MobileChromeIcon(
                        icon = Icons.Rounded.MoreHoriz,
                        contentDescription = "更多选项与详情",
                        sizeDp = if (isLandscape) 42 else 38,
                        iconSizeDp = if (isLandscape) 23 else 21,
                        onClick = { onOpenPanelTab(OsdPanel.DANMAKU, null) },
                    )
                }
            }
        }

        // 中央极简：播放态零遮挡；仅暂停且非拖动时浮现 72dp 琥珀金边磨砂播放圆钮
        if (!isPlaying && scrubbingPosMs == null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(MobileCapsuleGlassBrush)
                    .border(1.5.dp, CineArkPrimary.copy(alpha = 0.65f), CircleShape)
                    .arkInteractive(onClick = { onTogglePlayPause(); onUserInteraction() }),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "继续播放",
                    tint = CineArkGoldLight,
                    modifier = Modifier.size(38.dp),
                )
            }
        }

        // 底部柔和暗场渐晕 + 独立悬空磨砂胶囊台
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(MobileBottomScrimBrush)
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .navigationBarsPadding()
                .padding(horizontal = outerHPad)
                .padding(top = 20.dp, bottom = if (isLandscape) 14.dp else 16.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                modifier = Modifier
                    .then(if (isLandscape) Modifier.widthIn(max = 860.dp) else Modifier)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 悬空卫星胶囊：拖拽时间预览 / 跳过片头片尾
                if (scrubbingPosMs != null && duration > 0L) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .clip(MobilePillShape)
                            .background(MobileCapsuleGlassBrush)
                            .border(1.dp, ArkAccentGold.copy(alpha = 0.68f), MobilePillShape)
                            .padding(horizontal = 16.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = "${fmtMs(displayPos)} / ${fmtMs(duration)}",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = 14.5.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = CineArkGoldLight,
                        )
                    }
                }
                if (activeIntroPrompt != null && scrubbingPosMs == null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.End)
                            .height(38.dp)
                            .clip(MobilePillShape)
                            .background(CineArkGlassFillWarm)
                            .border(1.dp, CineArkPrimary.copy(alpha = 0.72f), MobilePillShape)
                            .arkInteractive(onClick = { onSkipIntro(activeIntroPrompt) })
                            .padding(horizontal = 15.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = null,
                                tint = CineArkGoldLight,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = resolveSkipSegmentLabel(activeIntroPrompt.kind),
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                            )
                        }
                    }
                }

                // 方案 B 核心：独立悬空磨砂胶囊控制台
                val consoleShape = if (isLandscape) MobileConsoleShapeLand else MobileConsoleShapePort
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(consoleShape)
                        .background(MobileConsoleGlassBrush)
                        .border(1.dp, MobileCapsuleBorderBrush, consoleShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onUserInteraction,
                        )
                        .padding(
                            horizontal = if (isLandscape) 18.dp else 14.dp,
                            vertical = if (isLandscape) 12.dp else 12.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(if (isLandscape) 8.dp else 10.dp),
                ) {
                    // 第 1 层：36dp 舒适触控热区进度条 + 13sp 等宽当前/剩余时间
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = fmtMs(displayPos),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = if (isLandscape) 13.sp else 12.5.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White.copy(alpha = 0.96f),
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                                .onSizeChanged { trackWidthPx = it.width.toFloat() }
                                .pointerInput(Unit) {
                                    detectTapGestures { offset ->
                                        val dur = curDuration
                                        if (dur > 0L) {
                                            val target = resolveTouchScrubTargetMs(offset.x, trackWidthPx, dur)
                                            curPlayer?.seekTo(target)
                                            curOnUserInteraction()
                                        }
                                    }
                                }
                                .pointerInput(Unit) {
                                    detectHorizontalDragGestures(
                                        onDragStart = { offset ->
                                            val dur = curDuration
                                            if (dur > 0L) {
                                                curOnScrubStateChange(true)
                                                val target = resolveTouchScrubTargetMs(offset.x, trackWidthPx, dur)
                                                scrubLastPosMs = target
                                                scrubbingPosMs = target
                                                curOnUserInteraction()
                                            }
                                        },
                                        onHorizontalDrag = { change, _ ->
                                            val dur = curDuration
                                            if (dur > 0L) {
                                                change.consume()
                                                val target = resolveTouchScrubTargetMs(change.position.x, trackWidthPx, dur)
                                                scrubLastPosMs = target
                                                scrubbingPosMs = target
                                                curOnUserInteraction()
                                            }
                                        },
                                        onDragEnd = {
                                            if (scrubbingPosMs != null) {
                                                curPlayer?.seekTo(scrubLastPosMs)
                                                scrubbingPosMs = null
                                                curOnScrubStateChange(false)
                                                curOnUserInteraction()
                                            }
                                        },
                                        onDragCancel = {
                                            scrubbingPosMs = null
                                            curOnScrubStateChange(false)
                                        },
                                    )
                                },
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            val frac = if (duration > 0L) (displayPos.toFloat() / duration).coerceIn(0f, 1f) else 0f
                            val bufFrac = if (duration > 0L) (bufferedPos.toFloat() / duration).coerceIn(frac, 1f) else 0f
                            val trackH = if (scrubbingPosMs != null) 8.dp else 5.dp
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(trackH)
                                    .clip(MobileTrackShape)
                                    .background(CineArkOnDark.copy(alpha = 0.22f)),
                            )
                            if (bufFrac > 0f) {
                                Box(
                                    Modifier
                                        .fillMaxWidth(bufFrac)
                                        .height(trackH)
                                        .clip(MobileTrackShape)
                                        .background(CineArkOnDark.copy(alpha = 0.40f)),
                                )
                            }
                            if (frac > 0f) {
                                Box(
                                    Modifier
                                        .fillMaxWidth(frac)
                                        .height(trackH)
                                        .clip(MobileTrackShape)
                                        .background(MobileProgressFillBrush),
                                )
                            }
                            if (markIntroOnBar && duration > 0L && controller.introSegments.isNotEmpty()) {
                                ProgressBarIntroMarkers(
                                    segments = controller.introSegments,
                                    durationMs = duration,
                                    modifier = Modifier.fillMaxWidth().height(trackH),
                                )
                            }
                            val thumbSize = if (scrubbingPosMs != null) 20.dp else 15.dp
                            val thumbPx = with(LocalDensity.current) { thumbSize.toPx() }
                            val maxOffsetPx = (trackWidthPx - thumbPx).coerceAtLeast(0f)
                            Box(
                                Modifier
                                    .offset { IntOffset((maxOffsetPx * frac).roundToInt(), 0) }
                                    .size(thumbSize)
                                    .clip(CircleShape)
                                    .background(Color.White)
                                    .border(2.5.dp, ArkAccentGold, CircleShape),
                            )
                        }
                        Text(
                            text = if (duration > 0L) "-${fmtMs(remainMs)}" else "--:--",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = if (isLandscape) 13.sp else 12.5.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            color = Color.White.copy(alpha = 0.72f),
                        )
                    }

                    // 第 2 层：横屏单行左右舒展布局；竖屏拆为「播控行 + 实体功能胶囊行」拒绝缩字挤压
                    if (isLandscape) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                MobilePlayPauseOrb(
                                    isPlaying = isPlaying,
                                    onClick = { onTogglePlayPause(); onUserInteraction() },
                                )
                                MobileChromeIcon(
                                    icon = Icons.Rounded.Replay10,
                                    contentDescription = "快退 10 秒",
                                    subtleGlass = true,
                                    sizeDp = 42,
                                    iconSizeDp = 24,
                                    onClick = { onQuickSeekDelta(-10_000L); onUserInteraction() },
                                )
                                MobileChromeIcon(
                                    icon = Icons.Rounded.Forward10,
                                    contentDescription = "快进 10 秒",
                                    subtleGlass = true,
                                    sizeDp = 42,
                                    iconSizeDp = 24,
                                    onClick = { onQuickSeekDelta(10_000L); onUserInteraction() },
                                )
                                if (hasNextEpisode) {
                                    MobileChromeIcon(
                                        icon = Icons.Rounded.SkipNext,
                                        contentDescription = "下一集",
                                        subtleGlass = true,
                                        sizeDp = 42,
                                        iconSizeDp = 24,
                                        onClick = { onNextEpisode(); onUserInteraction() },
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            ) {
                                if (hasEpisodes) {
                                    MobileCapsuleActionChip(
                                        label = "选集",
                                        icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                        onClick = onOpenEpisodes,
                                    )
                                }
                                MobileCapsuleActionChip(
                                    label = formatSpeedLabel(speed),
                                    active = isNonDefaultSpeed,
                                    onClick = { onOpenPanelTab(OsdPanel.PLAYBACK, PlaybackSubPanel.SPEED) },
                                )
                                MobileCapsuleActionChip(
                                    label = "字幕",
                                    icon = Icons.Rounded.Subtitles,
                                    active = hasActiveSub,
                                    activeDot = hasActiveSub,
                                    onClick = { onOpenPanelTab(OsdPanel.SUBTITLE, null) },
                                )
                                MobileCapsuleActionChip(
                                    label = "音轨",
                                    icon = Icons.Rounded.Audiotrack,
                                    onClick = { onOpenPanelTab(OsdPanel.AUDIO, null) },
                                )
                                MobileCapsuleActionChip(
                                    label = "更多",
                                    onClick = { onOpenPanelTab(OsdPanel.DANMAKU, null) },
                                )
                                MobileChromeIcon(
                                    icon = Icons.Rounded.ScreenRotation,
                                    contentDescription = "切换竖屏",
                                    subtleGlass = true,
                                    sizeDp = 40,
                                    iconSizeDp = 21,
                                    onClick = { onToggleOrientation(); onUserInteraction() },
                                )
                            }
                        }
                    } else {
                        // 竖屏主播控行：宽裕圆钮 + 独立旋屏按钮
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                MobilePlayPauseOrb(
                                    isPlaying = isPlaying,
                                    onClick = { onTogglePlayPause(); onUserInteraction() },
                                )
                                MobileChromeIcon(
                                    icon = Icons.Rounded.Replay10,
                                    contentDescription = "快退 10 秒",
                                    subtleGlass = true,
                                    sizeDp = 42,
                                    iconSizeDp = 23,
                                    onClick = { onQuickSeekDelta(-10_000L); onUserInteraction() },
                                )
                                MobileChromeIcon(
                                    icon = Icons.Rounded.Forward10,
                                    contentDescription = "快进 10 秒",
                                    subtleGlass = true,
                                    sizeDp = 42,
                                    iconSizeDp = 23,
                                    onClick = { onQuickSeekDelta(10_000L); onUserInteraction() },
                                )
                                if (hasNextEpisode) {
                                    MobileChromeIcon(
                                        icon = Icons.Rounded.SkipNext,
                                        contentDescription = "下一集",
                                        subtleGlass = true,
                                        sizeDp = 42,
                                        iconSizeDp = 23,
                                        onClick = { onNextEpisode(); onUserInteraction() },
                                    )
                                }
                            }
                            MobileChromeIcon(
                                icon = Icons.Rounded.ScreenRotation,
                                contentDescription = "切换横屏",
                                subtleGlass = true,
                                sizeDp = 42,
                                iconSizeDp = 22,
                                onClick = { onToggleOrientation(); onUserInteraction() },
                            )
                        }
                        // 竖屏功能胶囊行：38dp 实体磨砂胶囊，全量功能一键直达且绝不缩字
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (hasEpisodes) {
                                MobileCapsuleActionChip(
                                    label = "选集",
                                    icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                    onClick = onOpenEpisodes,
                                )
                            }
                            MobileCapsuleActionChip(
                                label = formatSpeedLabel(speed),
                                active = isNonDefaultSpeed,
                                onClick = { onOpenPanelTab(OsdPanel.PLAYBACK, PlaybackSubPanel.SPEED) },
                            )
                            MobileCapsuleActionChip(
                                label = "字幕",
                                icon = Icons.Rounded.Subtitles,
                                active = hasActiveSub,
                                activeDot = hasActiveSub,
                                onClick = { onOpenPanelTab(OsdPanel.SUBTITLE, null) },
                            )
                            MobileCapsuleActionChip(
                                label = "音轨",
                                icon = Icons.Rounded.Audiotrack,
                                onClick = { onOpenPanelTab(OsdPanel.AUDIO, null) },
                            )
                            MobileCapsuleActionChip(
                                label = "更多",
                                onClick = { onOpenPanelTab(OsdPanel.DANMAKU, null) },
                            )
                        }
                    }
                }
            }
        }
    }
}

private enum class MobileSheetTab(val label: String) {
    SUBTITLE("字幕"),
    AUDIO("音轨"),
    SPEED("倍速"),
    MORE("更多"),
}

/**
 * 方案 B 悬浮磨砂设置抽屉（与底部胶囊台同源材质）：
 * - 横屏：右侧 356dp 独立悬浮圆角磨砂舱；竖屏：底部圆角悬浮磨砂抽屉（带拖柄条）；
 * - 52dp+ 舒展单列触控行与 14~15sp 清晰字号，覆盖字幕、音轨、倍速、弹幕、画幅、版本、片头片尾标记、播放信息与影片详情。
 */
@Composable
internal fun MobilePlayerSheetPanel(
    activeTab: OsdPanel,
    onTabChange: (OsdPanel) -> Unit,
    subRoute: PlaybackSubPanel?,
    onSubRouteChange: (PlaybackSubPanel?) -> Unit,
    session: PlayerSession,
    controller: PlayerController,
    settings: AppSettingsStore.Settings,
    settingsStore: AppSettingsStore?,
    isLandscape: Boolean,
    aspectMode: PlayerAspectMode,
    onAspectModeChange: (PlayerAspectMode) -> Unit,
    onSpeedChanged: (Float) -> Unit,
    showInfoHud: Boolean,
    onToggleInfoHud: () -> Unit,
    onOpenItemDetails: (() -> Unit)?,
    onSwitchVersion: (MediaVersion) -> Unit,
    livePosMs: Long,
    liveDurMs: Long,
    onMarkIntroStart: (Long, Long) -> Unit,
    onMarkIntroEnd: (Long, Long) -> Unit,
    onMarkOutroStart: (Long, Long) -> Unit,
    onClearIntroMark: (Long) -> Unit,
    onClosePanel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedTab = when {
        activeTab == OsdPanel.SUBTITLE -> MobileSheetTab.SUBTITLE
        activeTab == OsdPanel.AUDIO -> MobileSheetTab.AUDIO
        activeTab == OsdPanel.PLAYBACK && subRoute == PlaybackSubPanel.SPEED -> MobileSheetTab.SPEED
        else -> MobileSheetTab.MORE
    }
    val tracksRev = controller.tracksRevision
    val currentSpeed = controller.playbackSpeed
    val dmState = controller.danmakuState
    val danmakuOn = controller.isDanmakuEnabled()
    val scrollState = rememberScrollState()

    LaunchedEffect(selectedTab, subRoute) {
        scrollState.scrollTo(0)
    }

    val selectedSub = remember(tracksRev, controller) { controller.selectedSubtitleTrackIndex() }
    val selectedAud = remember(tracksRev, controller) { controller.selectedAudioTrackIndex() }
    val subTracks = remember(tracksRev, controller) { controller.subtitleTracks() }
    val audioTracks = remember(tracksRev, controller) { controller.audioTracks() }

    val panelShape = if (isLandscape) MobileSheetSideShape else MobileSheetBottomShape
    val sizingModifier = if (isLandscape) {
        Modifier
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.End + WindowInsetsSides.Vertical))
            .padding(end = 14.dp, top = 14.dp, bottom = 14.dp)
            .width(356.dp)
            .fillMaxHeight()
    } else {
        Modifier
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .navigationBarsPadding()
            .padding(horizontal = 10.dp, vertical = 10.dp)
            .fillMaxWidth()
            .wrapContentHeight()
            .heightIn(max = 520.dp)
    }

    Column(
        modifier = modifier
            .then(sizingModifier)
            .clip(panelShape)
            .background(MobileSheetGlassBrush)
            .border(1.dp, MobileCapsuleBorderBrush, panelShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        if (!isLandscape) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 10.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(MobileTrackShape)
                    .background(Color.White.copy(alpha = 0.28f)),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MobileSheetTabBarShape)
                .background(Color.Black.copy(alpha = 0.28f))
                .border(1.dp, CineArkGlassBorder.copy(alpha = 0.55f), MobileSheetTabBarShape)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MobileSheetTab.entries.forEach { tab ->
                val isSel = tab == selectedTab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(MobileSheetTabShape)
                        .background(if (isSel) CineArkPrimary.copy(alpha = 0.22f) else Color.Transparent)
                        .border(
                            width = 1.dp,
                            color = if (isSel) CineArkPrimary.copy(alpha = 0.55f) else Color.Transparent,
                            shape = MobileSheetTabShape,
                        )
                        .arkInteractive(onClick = {
                            when (tab) {
                                MobileSheetTab.SUBTITLE -> {
                                    onTabChange(OsdPanel.SUBTITLE)
                                    onSubRouteChange(null)
                                }
                                MobileSheetTab.AUDIO -> {
                                    onTabChange(OsdPanel.AUDIO)
                                    onSubRouteChange(null)
                                }
                                MobileSheetTab.SPEED -> {
                                    onTabChange(OsdPanel.PLAYBACK)
                                    onSubRouteChange(PlaybackSubPanel.SPEED)
                                }
                                MobileSheetTab.MORE -> {
                                    onTabChange(OsdPanel.DANMAKU)
                                    onSubRouteChange(null)
                                }
                            }
                        }),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                        fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isSel) CineArkGoldLight else ArkTextSecondary,
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = isLandscape)
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when {
                selectedTab == MobileSheetTab.SUBTITLE -> {
                    MobileSheetOptionRow(
                        title = "关闭字幕",
                        selected = selectedSub == null,
                        onClick = {
                            controller.disableSubtitles()
                            settingsStore?.setSubtitleEnabled(false)
                        },
                    )
                    subTracks.forEach { (idx, label) ->
                        val (cleanTitle, badges) = parseSubtitleTrackDisplay(label)
                        MobileSheetOptionRow(
                            title = cleanTitle,
                            badges = badges,
                            selected = selectedSub == idx,
                            onClick = {
                                controller.selectSubtitleTrack(idx)
                                settingsStore?.setSubtitleEnabled(true)
                            },
                        )
                    }
                    MobileSheetSectionLabel("字号")
                    MobileSheetSegmentedRow(
                        options = MobileSubSizeSteps,
                        selected = settings.subtitleSize,
                        onSelect = { next ->
                            settingsStore?.setSubtitleSize(next)
                            controller.setAssFontScaleForLabel(next)
                        },
                    )
                }

                selectedTab == MobileSheetTab.AUDIO -> {
                    if (audioTracks.isEmpty()) {
                        MobileSheetOptionRow(
                            title = "无可用音轨",
                            selected = false,
                            onClick = onClosePanel,
                        )
                    } else {
                        audioTracks.forEach { (idx, label) ->
                            MobileSheetOptionRow(
                                title = label,
                                subtitle = if (selectedAud == idx) "当前播放" else null,
                                selected = selectedAud == idx,
                                onClick = { controller.selectAudioTrack(idx) },
                            )
                        }
                    }
                }

                selectedTab == MobileSheetTab.SPEED -> {
                    MobileSheetSectionLabel("倍速")
                    SPEED_OPTIONS.chunked(3).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowItems.forEach { sp ->
                                val isSel = abs(currentSpeed - sp) < 0.02f
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp)
                                        .clip(MobileSheetRowShape)
                                        .background(
                                            if (isSel) CineArkPrimary.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = if (isSel) ArkAccentGold.copy(alpha = 0.78f) else CineArkGlassBorder.copy(alpha = 0.55f),
                                            shape = MobileSheetRowShape,
                                        )
                                        .arkInteractive(onClick = {
                                            controller.setPlaybackSpeed(sp)
                                            onSpeedChanged(sp)
                                            onClosePanel()
                                        }),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = formatSpeedLabel(sp),
                                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp),
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSel) CineArkGoldLight else Color.White,
                                    )
                                }
                            }
                        }
                    }
                }

                subRoute == PlaybackSubPanel.VERSION -> {
                    MobileSheetSectionLabel("视频版本")
                    session.item.mediaVersions.forEach { ver ->
                        val meta = listOfNotNull(
                            ver.resolution,
                            ver.videoRange,
                            ver.audioSummary,
                            ver.bitrate?.let { "%.1f Mbps".format(it / 1_000_000.0) },
                        ).joinToString(" · ")
                        val isCurrent = ver.id == session.activeVersionId ||
                            (session.activeVersionId == null && ver.id == session.item.mediaVersions.firstOrNull()?.id)
                        MobileSheetOptionRow(
                            title = ver.name,
                            subtitle = meta.ifBlank { null },
                            selected = isCurrent,
                            onClick = { if (!isCurrent) onSwitchVersion(ver) },
                        )
                    }
                    MobileSheetBackRow(onClick = { onSubRouteChange(null) })
                }

                subRoute == PlaybackSubPanel.INTRO_MARKS -> {
                    val segs = controller.introSegments
                    val opSeg = segs.firstOrNull { it.kind == IntroKind.OP }
                    val edSeg = segs.firstOrNull { it.kind == IntroKind.ED }
                    val scopeTag = if (session.item.seriesId != null) "本季" else "本片"
                    val hasManual = segs.any { it.source.equals("manual", true) }
                    MobileSheetSectionLabel("当前识别区间")
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MobileSheetRowShape)
                            .background(Color.White.copy(alpha = 0.05f))
                            .border(1.dp, CineArkGlassBorder.copy(alpha = 0.45f), MobileSheetRowShape)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = if (opSeg != null) "片头 ${fmtMs(opSeg.startMs)}–${fmtMs(opSeg.endMs)}" else "片头：未识别",
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                            color = CineArkInfoSoft,
                        )
                        Text(
                            text = if (edSeg != null) "片尾 ${fmtMs(edSeg.startMs)}–${fmtMs(edSeg.endMs)}" else "片尾：未识别",
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                            color = CineArkWarningSoft,
                        )
                    }
                    MobileSheetActionRow(
                        title = "片头起点",
                        trailingText = fmtMs(livePosMs),
                        onClick = { onMarkIntroStart(livePosMs, liveDurMs) },
                    )
                    MobileSheetActionRow(
                        title = "片头结束",
                        trailingText = fmtMs(livePosMs),
                        accent = CineArkGoldLight,
                        onClick = { onMarkIntroEnd(livePosMs, liveDurMs) },
                    )
                    MobileSheetActionRow(
                        title = "片尾开始",
                        trailingText = fmtMs(livePosMs),
                        accent = CineArkWarning,
                        onClick = { onMarkOutroStart(livePosMs, liveDurMs) },
                    )
                    if (hasManual) {
                        MobileSheetActionRow(
                            title = "清除${scopeTag}标记",
                            trailingText = "恢复自动",
                            accent = CineArkErrorSoft,
                            onClick = { onClearIntroMark(liveDurMs) },
                        )
                    }
                    MobileSheetBackRow(onClick = { onSubRouteChange(null) })
                }

                subRoute == PlaybackSubPanel.DANMAKU_PICKER -> {
                    val defaultQuery = session.item.seriesName?.takeIf { it.isNotBlank() } ?: session.item.name
                    val epNum = session.item.indexNumber ?: 1
                    val durMs = (session.item.runTicks ?: 0L) / 10_000L
                    val isLocalOnly = AppSettingsStore.parseDanmakuSources(settings.danmakuSource)
                        .none { it == "弹弹play" || it == "自定义" }
                    var queryInput by remember(session.item.id) {
                        mutableStateOf(controller.danmakuSearchQuery.ifBlank { defaultQuery })
                    }
                    var pickedAnime by remember(session.item.id, subRoute) {
                        mutableStateOf<DanmakuCandidateAnime?>(null)
                    }
                    val keyboard = LocalSoftwareKeyboardController.current

                    LaunchedEffect(session.item.id, subRoute) {
                        if (!isLocalOnly && controller.danmakuCandidates.isEmpty() && !controller.danmakuSearchLoading && queryInput.isNotBlank()) {
                            controller.searchDanmakuCandidates(
                                keyword = queryInput,
                                sourceSetting = settings.danmakuSource,
                                customBaseUrl = settings.danmakuCustomUrl,
                                episodeHint = epNum,
                            )
                        }
                    }

                    val triggerSearch: () -> Unit = {
                        keyboard?.hide()
                        pickedAnime = null
                        controller.searchDanmakuCandidates(
                            keyword = queryInput,
                            sourceSetting = settings.danmakuSource,
                            customBaseUrl = settings.danmakuCustomUrl,
                            episodeHint = epNum,
                        )
                    }

                    val activeAnime = pickedAnime
                    if (activeAnime == null) {
                        MobileSheetSectionLabel("手动搜片 / 选集")
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .clip(MobileSheetRowShape)
                                    .background(Color.Black.copy(alpha = 0.28f))
                                    .border(1.dp, CineArkGlassBorder.copy(alpha = 0.6f), MobileSheetRowShape)
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = ArkTextSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                                BasicTextField(
                                    value = queryInput,
                                    onValueChange = { queryInput = it },
                                    singleLine = true,
                                    cursorBrush = SolidColor(CineArkGoldLight),
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 14.sp,
                                        color = Color.White,
                                    ),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(
                                        onSearch = { triggerSearch() },
                                        onDone = { triggerSearch() },
                                    ),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .height(44.dp)
                                    .clip(MobileSheetRowShape)
                                    .background(ArkFocusBg)
                                    .arkInteractive(onClick = triggerSearch)
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (controller.danmakuSearchLoading) "…" else "搜索",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = ArkFocusText,
                                )
                            }
                        }
                        MobileSheetActionRow(
                            icon = Icons.Rounded.Refresh,
                            title = "按当前影片重新自动匹配",
                            trailingText = defaultQuery,
                            accent = CineArkGoldLight,
                            onClick = {
                                controller.loadDanmaku(
                                    animeName = defaultQuery,
                                    episode = epNum,
                                    durationMs = durMs,
                                    sourceSetting = settings.danmakuSource,
                                    customBaseUrl = settings.danmakuCustomUrl,
                                    seasonNumber = session.item.parentIndexNumber,
                                    forceRefresh = true,
                                    releaseYear = session.item.year,
                                    isMovie = when (session.item.type) {
                                        app.cineark.tv.feature.server.ItemType.MOVIE -> true
                                        app.cineark.tv.feature.server.ItemType.EPISODE -> false
                                        else -> null
                                    },
                                    originalTitle = session.danmakuOriginalTitle
                                        ?: session.item.originalTitle?.takeIf { session.item.type == app.cineark.tv.feature.server.ItemType.MOVIE },
                                    seasonName = session.danmakuSeasonName ?: session.item.seasonName,
                                )
                                onSubRouteChange(null)
                            },
                        )

                        when {
                            isLocalOnly -> Text(
                                text = "当前仅启用「仅本地」源，请在设置中勾选自定义或弹弹play 后搜片",
                                style = MaterialTheme.typography.labelMedium,
                                color = CineArkWarning,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                            )
                            controller.danmakuSearchLoading -> Text(
                                text = "正在搜索「$queryInput」…",
                                style = MaterialTheme.typography.labelMedium,
                                color = CineArkInfoSoft,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                            )
                            controller.danmakuCandidates.isEmpty() -> Text(
                                text = controller.danmakuSearchError ?: "输入片名关键词后点击搜索",
                                style = MaterialTheme.typography.labelMedium,
                                color = ArkTextSecondary,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                            )
                            else -> controller.danmakuCandidates.forEach { anime ->
                                val isCurrent = anime.animeTitle == dmState.matchedTitle
                                val meta = listOfNotNull(
                                    anime.sourceLabel,
                                    anime.typeLabel,
                                    "共 ${anime.episodes.size} 集",
                                ).joinToString(" · ")
                                MobileSheetOptionRow(
                                    title = anime.animeTitle,
                                    subtitle = meta,
                                    selected = isCurrent,
                                    onClick = {
                                        if (anime.episodes.size == 1) {
                                            controller.selectDanmakuCandidateEpisode(anime, anime.episodes[0], durMs)
                                            onSubRouteChange(null)
                                        } else if (anime.episodes.isNotEmpty()) {
                                            pickedAnime = anime
                                        }
                                    },
                                )
                            }
                        }
                        MobileSheetBackRow(onClick = { onSubRouteChange(null) })
                    } else {
                        MobileSheetSectionLabel("${activeAnime.animeTitle} · 选集")
                        activeAnime.episodes.forEach { ep ->
                            val isCurrentEp = activeAnime.animeTitle == dmState.matchedTitle &&
                                ep.episodeTitle == dmState.matchedEpisodeTitle
                            val sub = when {
                                isCurrentEp -> "当前弹幕"
                                ep.episodeNumber == epNum -> "推荐 · 对应当前第 $epNum 集"
                                else -> null
                            }
                            MobileSheetOptionRow(
                                title = ep.episodeTitle,
                                subtitle = sub,
                                selected = isCurrentEp,
                                onClick = {
                                    controller.selectDanmakuCandidateEpisode(activeAnime, ep, durMs)
                                    pickedAnime = null
                                    onSubRouteChange(null)
                                },
                            )
                        }
                        MobileSheetBackRow(onClick = { pickedAnime = null })
                    }
                }

                else -> {
                    val (dmSub, dmWarn) = formatDanmakuTileStatus(dmState.loading, dmState.count, dmState.message)
                    MobileSheetSectionLabel("详情与播放")
                    MobileSheetActionRow(
                        icon = Icons.Rounded.Info,
                        title = "播放信息",
                        trailingText = if (showInfoHud) "已开启" else "查看",
                        accent = if (showInfoHud) CineArkGoldLight else Color.White,
                        onClick = {
                            onToggleInfoHud()
                            onClosePanel()
                        },
                    )
                    if (onOpenItemDetails != null && session.item.id != "ext") {
                        MobileSheetActionRow(
                            icon = Icons.Rounded.Movie,
                            title = "影片详情",
                            showChevron = true,
                            onClick = {
                                onClosePanel()
                                onOpenItemDetails()
                            },
                        )
                    }
                    MobileSheetActionRow(
                        icon = Icons.Rounded.AspectRatio,
                        title = "画面比例",
                        trailingText = aspectMode.label,
                        onClick = { onAspectModeChange(aspectMode.next()) },
                    )
                    if (session.item.mediaVersions.size > 1) {
                        MobileSheetActionRow(
                            icon = Icons.Rounded.VideoSettings,
                            title = "视频版本",
                            trailingText = "共 ${session.item.mediaVersions.size} 版",
                            showChevron = true,
                            onClick = {
                                onTabChange(OsdPanel.PLAYBACK)
                                onSubRouteChange(PlaybackSubPanel.VERSION)
                            },
                        )
                    }
                    MobileSheetActionRow(
                        icon = Icons.Rounded.Bookmarks,
                        title = "片头片尾标记",
                        trailingText = formatIntroStatusBrief(controller.introSegments),
                        accent = CineArkSuccessSoft,
                        showChevron = true,
                        onClick = {
                            onTabChange(OsdPanel.PLAYBACK)
                            onSubRouteChange(PlaybackSubPanel.INTRO_MARKS)
                        },
                    )

                    MobileSheetSectionLabel("弹幕控制")
                    MobileSheetActionRow(
                        icon = Icons.Rounded.ChatBubbleOutline,
                        title = "弹幕",
                        trailingText = if (danmakuOn) "已开启" else "已关闭",
                        accent = if (danmakuOn) CineArkGoldLight else ArkTextSecondary,
                        onClick = {
                            controller.setDanmakuEnabled(!danmakuOn)
                            settingsStore?.setDanmakuEnabled(!danmakuOn)
                        },
                    )
                    MobileSheetActionRow(
                        icon = Icons.Rounded.Search,
                        title = if (dmState.loading) "搜索中…" else "搜片 / 选集",
                        trailingText = dmSub,
                        accent = if (dmWarn) CineArkWarning else CineArkSuccessSoft,
                        showChevron = true,
                        onClick = {
                            onTabChange(OsdPanel.PLAYBACK)
                            onSubRouteChange(PlaybackSubPanel.DANMAKU_PICKER)
                        },
                    )
                    MobileDanmakuOffsetRow(
                        offsetMs = controller.danmakuOffsetMs,
                        onAdjust = { delta -> controller.adjustDanmakuOffsetMs(delta) },
                        onReset = { controller.setDanmakuOffsetMs(0L) },
                    )
                    val curOpacityLabel = "${(settings.danmakuOpacity.coerceIn(0.2f, 1.0f) * 100).toInt()}%"
                    MobileSheetSegmentedRow(
                        options = BENTO_OPACITY_STEPS.map { "${(it * 100).toInt()}%" },
                        selected = curOpacityLabel,
                        onSelect = { label ->
                            val next = label.removeSuffix("%").toIntOrNull()?.div(100f) ?: return@MobileSheetSegmentedRow
                            settingsStore?.setDanmakuOpacity(next)
                            controller.applyDanmakuStyle(next, settings.danmakuFontSize, settings.danmakuSpeed, settings.danmakuArea)
                        },
                    )
                    MobileSheetSegmentedRow(
                        options = MobileDmFontSteps,
                        selected = settings.danmakuFontSize,
                        onSelect = { next ->
                            settingsStore?.setDanmakuFontSize(next)
                            controller.applyDanmakuStyle(settings.danmakuOpacity, next, settings.danmakuSpeed, settings.danmakuArea)
                        },
                    )
                    MobileSheetSegmentedRow(
                        options = MobileDmSpeedSteps,
                        selected = settings.danmakuSpeed,
                        onSelect = { next ->
                            settingsStore?.setDanmakuSpeed(next)
                            controller.applyDanmakuStyle(settings.danmakuOpacity, settings.danmakuFontSize, next, settings.danmakuArea)
                        },
                    )
                    MobileSheetSegmentedRow(
                        options = MobileDmAreaSteps.map(::danmakuAreaShortLabel),
                        selected = danmakuAreaShortLabel(settings.danmakuArea),
                        onSelect = { short ->
                            val next = MobileDmAreaSteps.firstOrNull { danmakuAreaShortLabel(it) == short } ?: "全屏"
                            settingsStore?.setDanmakuArea(next)
                            controller.applyDanmakuStyle(settings.danmakuOpacity, settings.danmakuFontSize, settings.danmakuSpeed, next)
                        },
                    )
                }
            }
        }
    }
}

/** 方案 B 主播放/暂停圆钮：暂停时呈琥珀金高亮，播放时呈磨砂高对比圆钮。 */
@Composable
private fun MobilePlayPauseOrb(
    isPlaying: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(CircleShape)
            .then(
                if (isPlaying) {
                    Modifier
                        .background(Color.White.copy(alpha = 0.14f))
                        .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                } else {
                    Modifier
                        .background(MobilePlayGoldBrush)
                        .border(1.dp, CineArkGoldLight, CircleShape)
                },
            )
            .arkInteractive(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = if (isPlaying) "暂停" else "播放",
            tint = if (isPlaying) Color.White else ArkFocusText,
            modifier = Modifier.size(26.dp),
        )
    }
}

@Composable
private fun MobileChromeIcon(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = Color.White.copy(alpha = 0.94f),
    active: Boolean = false,
    subtleGlass: Boolean = false,
    sizeDp: Int = 42,
    iconSizeDp: Int = 22,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .then(
                when {
                    active -> Modifier
                        .background(CineArkPrimary.copy(alpha = 0.22f))
                        .border(1.dp, CineArkPrimary.copy(alpha = 0.55f), CircleShape)
                    subtleGlass -> Modifier
                        .background(Color.White.copy(alpha = 0.08f))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                    else -> Modifier
                },
            )
            .arkInteractive(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(iconSizeDp.dp),
        )
    }
}

/** 方案 B 实体磨砂功能胶囊（选集 / 倍速 / 字幕 / 音轨 / 更多）。 */
@Composable
private fun MobileCapsuleActionChip(
    label: String,
    icon: ImageVector? = null,
    active: Boolean = false,
    activeDot: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .height(38.dp)
            .clip(MobilePillShape)
            .background(
                if (active) CineArkPrimary.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.09f),
            )
            .border(
                width = 1.dp,
                color = if (active) CineArkPrimary.copy(alpha = 0.56f) else Color.White.copy(alpha = 0.15f),
                shape = MobilePillShape,
            )
            .arkInteractive(onClick = onClick)
            .padding(horizontal = if (icon != null) 12.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (active) CineArkGoldLight else Color.White.copy(alpha = 0.90f),
                modifier = Modifier.size(17.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            color = if (active) CineArkGoldLight else Color.White.copy(alpha = 0.95f),
            maxLines = 1,
        )
        if (activeDot) {
            Box(
                Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(ArkAccentGold),
            )
        }
    }
}

@Composable
private fun MobileSheetSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
        fontWeight = FontWeight.SemiBold,
        color = ArkTextSecondary,
        modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 2.dp),
    )
}

@Composable
private fun MobileSheetOptionRow(
    title: String,
    subtitle: String? = null,
    badges: List<String> = emptyList(),
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(MobileSheetRowShape)
            .background(if (selected) CineArkPrimary.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.055f))
            .border(
                width = 1.dp,
                color = if (selected) ArkAccentGold.copy(alpha = 0.62f) else CineArkGlassBorder.copy(alpha = 0.45f),
                shape = MobileSheetRowShape,
            )
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                badges.forEach { b ->
                    Box(
                        modifier = Modifier
                            .clip(MobileBadgeShape)
                            .background(CineArkGlassHighlight)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(b, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = CineArkGoldLight, maxLines = 1)
                    }
                }
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                    color = ArkTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "已选中",
                tint = ArkAccentGold,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun MobileSheetActionRow(
    title: String,
    icon: ImageVector? = null,
    trailingText: String? = null,
    accent: Color = Color.White,
    showChevron: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(MobileSheetRowShape)
            .background(Color.White.copy(alpha = 0.055f))
            .border(1.dp, CineArkGlassBorder.copy(alpha = 0.45f), MobileSheetRowShape)
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent.copy(alpha = 0.92f),
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!trailingText.isNullOrBlank()) {
            Text(
                text = trailingText,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                color = if (accent == Color.White) ArkTextSecondary else accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 140.dp),
            )
        }
        if (showChevron) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = ArkTextSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun MobileSheetSegmentedRow(
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MobileSheetRowShape)
            .background(Color.Black.copy(alpha = 0.26f))
            .border(1.dp, CineArkGlassBorder.copy(alpha = 0.45f), MobileSheetRowShape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { opt ->
            val active = opt == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(MobileSheetTabShape)
                    .background(if (active) ArkFocusBg else Color.Transparent)
                    .arkInteractive(onClick = { onSelect(opt) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = opt,
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    color = if (active) ArkFocusText else CineArkOnDark.copy(alpha = 0.78f),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun MobileDanmakuOffsetRow(
    offsetMs: Long,
    onAdjust: (Long) -> Unit,
    onReset: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MobileSheetRowShape)
            .background(Color.Black.copy(alpha = 0.24f))
            .border(1.dp, CineArkGlassBorder.copy(alpha = 0.45f), MobileSheetRowShape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "时间偏移",
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                fontWeight = FontWeight.Medium,
                color = CineArkOnDark.copy(alpha = 0.88f),
            )
            Text(
                text = formatDanmakuOffsetLabel(offsetMs),
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                fontWeight = FontWeight.SemiBold,
                color = if (offsetMs == 0L) ArkTextSecondary else CineArkGoldLight,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val steps = listOf(
                "-5s" to { onAdjust(-DANMAKU_OFFSET_COARSE_STEP_MS) },
                "-0.5s" to { onAdjust(-DANMAKU_OFFSET_FINE_STEP_MS) },
                "归零" to onReset,
                "+0.5s" to { onAdjust(+DANMAKU_OFFSET_FINE_STEP_MS) },
                "+5s" to { onAdjust(+DANMAKU_OFFSET_COARSE_STEP_MS) },
            )
            steps.forEach { (label, action) ->
                val isResetActive = label == "归零" && offsetMs != 0L
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(MobileSheetTabShape)
                        .background(if (isResetActive) ArkFocusBg else Color.White.copy(alpha = 0.08f))
                        .arkInteractive(onClick = action),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = if (isResetActive) FontWeight.Bold else FontWeight.Medium,
                        color = if (isResetActive) ArkFocusText else Color.White,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun MobileSheetBackRow(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(MobileSheetRowShape)
            .background(Color.White.copy(alpha = 0.07f))
            .border(1.dp, CineArkGlassBorder.copy(alpha = 0.50f), MobileSheetRowShape)
            .arkInteractive(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "返回",
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.5.sp),
            fontWeight = FontWeight.SemiBold,
            color = CineArkGoldLight,
        )
    }
}
