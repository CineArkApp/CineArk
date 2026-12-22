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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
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
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.VideoSettings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.settings.AppSettingsStore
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
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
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
private val MobileHudShape = RoundedCornerShape(14.dp)
private val MobileBadgeShape = RoundedCornerShape(4.dp)
private val MobileTrackShape = RoundedCornerShape(99.dp)
private val MobileSheetSideShape = RoundedCornerShape(20.dp)
private val MobileSheetBottomShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 18.dp, bottomEnd = 18.dp)
private val MobileSheetRowShape = RoundedCornerShape(13.dp)
private val MobileSheetTabBarShape = RoundedCornerShape(13.dp)
private val MobileSheetTabShape = RoundedCornerShape(9.dp)
private val MobileDmFontSteps = listOf("小", "标准", "大")
private val MobileDmSpeedSteps = listOf("0.75×", "1×", "1.25×", "1.5×")
private val MobileDmAreaSteps = listOf("1/4 屏", "半屏", "3/4 屏", "全屏")
private val MobileSubSizeSteps = listOf("小", "标准", "大", "特大")

private val MobileTopScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to Color(0xFF06080C).copy(alpha = 0.84f),
        0.65f to Color(0xFF06080C).copy(alpha = 0.36f),
        1.0f to Color.Transparent,
    ),
)
private val MobileBottomScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to Color.Transparent,
        0.52f to Color(0xFF05070B).copy(alpha = 0.68f),
        1.0f to Color(0xFF05070B).copy(alpha = 0.94f),
    ),
)
private val MobileSheetGlassBrush = Brush.verticalGradient(
    listOf(CineArkSurfaceElevated.copy(alpha = 0.95f), CineArkBg.copy(alpha = 0.97f)),
)

private sealed interface TouchGestureHud {
    data class Level(val isBrightness: Boolean, val fraction: Float) : TouchGestureHud
    data class QuickLabel(val text: String, val icon: ImageVector? = null) : TouchGestureHud
    data class SpeedBoost(val speed: Float) : TouchGestureHud
}

/**
 * 手机/平板触控手势层：
 * - 单击显隐播控栏（锁屏态仅显隐左侧解锁按钮）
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
                            TouchDragAxis.SEEK -> curSeekCommit(latestSeekMs)
                            TouchDragAxis.BRIGHTNESS, TouchDragAxis.VOLUME -> {
                                if (activeHud is TouchGestureHud.Level) activeHud = null
                            }
                            TouchDragAxis.NONE -> Unit
                        }
                        axis = TouchDragAxis.NONE
                    },
                    onDragCancel = {
                        when (axis) {
                            TouchDragAxis.SEEK -> curSeekCancel()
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
                .displayCutoutPadding()
                .padding(top = 20.dp),
        ) {
            val sp = (hud as? TouchGestureHud.SpeedBoost)?.speed ?: 2.0f
            Row(
                modifier = Modifier
                    .clip(MobilePillShape)
                    .background(CineArkPrimary.copy(alpha = 0.92f))
                    .padding(horizontal = 16.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Speed,
                    contentDescription = null,
                    tint = Color.Black,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "${formatSpeedLabel(sp)}× 倍速播放中",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.Black,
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
                        .background(CineArkGlassFillStrong)
                        .border(1.dp, CineArkGlassBorderStrong, MobileHudShape)
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = ArkAccentGold,
                        modifier = Modifier.size(22.dp),
                    )
                    Box(
                        modifier = Modifier
                            .width(120.dp)
                            .height(6.dp)
                            .clip(MobileTrackShape)
                            .background(CineArkOnDark.copy(alpha = 0.24f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(lvl.fraction.coerceIn(0f, 1f))
                                .fillMaxHeight()
                                .background(ArkAccentGold),
                        )
                    }
                    Text(
                        text = "${(lvl.fraction * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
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
                        .background(CineArkGlassFillStrong)
                        .border(1.dp, CineArkGlassBorderStrong, MobilePillShape)
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (lbl.icon != null) {
                        Icon(
                            imageVector = lbl.icon,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Text(
                        text = lbl.text,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                }
            }
        }
    }
}

/** 方案 A 锁屏防误触胶囊：左上角紧凑金边提示，不遮挡画面中央与人物。 */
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
                .displayCutoutPadding()
                .padding(start = 16.dp, top = 14.dp)
                .clip(MobilePillShape)
                .background(CineArkGlassFillStrong)
                .border(1.dp, ArkAccentGold.copy(alpha = 0.72f), MobilePillShape)
                .arkInteractive(onClick = onUnlock)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = "点击解锁屏幕",
                tint = CineArkGoldLight,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "已锁屏 · 点击解锁",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = CineArkGoldLight,
                maxLines = 1,
            )
        }
    }
}

/**
 * 方案 A（极简影院 · 浮动双层坞）手机/平板触控播控外壳：
 * - 顶部柔和渐变：返回 + 两行标题与规格/预计结束时间 + 播放信息 HUD + 锁屏 + 更多；
 * - 中央播放态零遮挡，仅暂停时浮现轻透圆角玻璃播放按钮；
 * - 底部浮动双层坞：自适应粗细进度条（当前时间 / 剩余时间）+ 固定无截断功能行。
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
    val hPad = if (isLandscape) 20.dp else 14.dp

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
        // 顶部柔和暗场栏：返回 + 两行片名/规格 + 播放信息 HUD + 锁屏 + 更多
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(MobileTopScrimBrush)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onUserInteraction,
                )
                .displayCutoutPadding()
                .padding(horizontal = hPad, vertical = if (isLandscape) 12.dp else 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MobileChromeIcon(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "退出播放",
                    sizeDp = 36,
                    iconSizeDp = 21,
                    onClick = onExitPlayer,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = title.ifBlank { "正在播放" },
                        style = if (isLandscape) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (badges.isNotEmpty() || metaLine.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            badges.forEach { b ->
                                Box(
                                    Modifier
                                        .clip(MobileBadgeShape)
                                        .background(Color.White.copy(alpha = 0.13f))
                                        .padding(horizontal = 4.5.dp, vertical = 1.dp),
                                ) {
                                    Text(
                                        text = b,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                        fontWeight = FontWeight.SemiBold,
                                        color = CineArkGoldLight,
                                        maxLines = 1,
                                    )
                                }
                            }
                            if (metaLine.isNotBlank()) {
                                Text(
                                    text = metaLine,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    color = Color.White.copy(alpha = 0.68f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                MobileChromeIcon(
                    icon = Icons.Rounded.Info,
                    contentDescription = "播放信息与详情",
                    tint = if (showInfoHud) CineArkGoldLight else Color.White.copy(alpha = 0.94f),
                    sizeDp = 36,
                    iconSizeDp = 19,
                    onClick = { onToggleInfoHud(); onUserInteraction() },
                )
                MobileChromeIcon(
                    icon = Icons.Rounded.LockOpen,
                    contentDescription = "锁定屏幕",
                    sizeDp = 36,
                    iconSizeDp = 19,
                    onClick = onLockScreen,
                )
                MobileChromeIcon(
                    icon = Icons.Rounded.MoreHoriz,
                    contentDescription = "更多选项与详情",
                    sizeDp = 36,
                    iconSizeDp = 20,
                    onClick = { onOpenPanelTab(OsdPanel.DANMAKU, null) },
                )
            }
        }

        // 中央极简：播放态零遮挡；仅暂停且非拖动时浮现轻透玻璃播放圆钮
        if (!isPlaying && scrubbingPosMs == null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(58.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF0C0F16).copy(alpha = 0.58f))
                    .border(1.dp, Color.White.copy(alpha = 0.26f), CircleShape)
                    .arkInteractive(onClick = { onTogglePlayPause(); onUserInteraction() }),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "继续播放",
                    tint = Color.White,
                    modifier = Modifier.size(30.dp),
                )
            }
        }

        // 底部浮动双层坞：自适应进度条（当前 / 剩余时间）+ 固定无截断功能行
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(MobileBottomScrimBrush)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onUserInteraction,
                )
                .displayCutoutPadding()
                .navigationBarsPadding()
                .padding(horizontal = hPad)
                .padding(top = 18.dp, bottom = if (isLandscape) 12.dp else 18.dp),
            verticalArrangement = Arrangement.spacedBy(if (isLandscape) 6.dp else 8.dp),
        ) {
            if (scrubbingPosMs != null && duration > 0L) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .clip(MobilePillShape)
                        .background(CineArkGlassFillStrong)
                        .border(1.dp, ArkAccentGold.copy(alpha = 0.55f), MobilePillShape)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "${fmtMs(displayPos)} / ${fmtMs(duration)}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = CineArkGoldLight,
                    )
                }
            }
            if (activeIntroPrompt != null && scrubbingPosMs == null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.End)
                        .padding(bottom = 2.dp)
                        .clip(MobilePillShape)
                        .background(CineArkGlassFillStrong)
                        .border(1.dp, Color.White.copy(alpha = 0.24f), MobilePillShape)
                        .arkInteractive(onClick = { onSkipIntro(activeIntroPrompt) })
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = null,
                            tint = CineArkGoldLight,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = resolveSkipSegmentLabel(activeIntroPrompt.kind),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = fmtMs(displayPos),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.5.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.94f),
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(28.dp)
                        .onSizeChanged { trackWidthPx = it.width.toFloat() }
                        .pointerInput(duration) {
                            detectTapGestures { offset ->
                                if (duration > 0L) {
                                    val target = resolveTouchScrubTargetMs(offset.x, trackWidthPx, duration)
                                    player?.seekTo(target)
                                    onUserInteraction()
                                }
                            }
                        }
                        .pointerInput(duration) {
                            detectHorizontalDragGestures(
                                onDragStart = { offset ->
                                    if (duration > 0L) {
                                        onScrubStateChange(true)
                                        val target = resolveTouchScrubTargetMs(offset.x, trackWidthPx, duration)
                                        scrubLastPosMs = target
                                        scrubbingPosMs = target
                                        onUserInteraction()
                                    }
                                },
                                onHorizontalDrag = { change, _ ->
                                    if (duration > 0L) {
                                        change.consume()
                                        val target = resolveTouchScrubTargetMs(change.position.x, trackWidthPx, duration)
                                        scrubLastPosMs = target
                                        scrubbingPosMs = target
                                        onUserInteraction()
                                    }
                                },
                                onDragEnd = {
                                    if (scrubbingPosMs != null) {
                                        player?.seekTo(scrubLastPosMs)
                                        scrubbingPosMs = null
                                        onScrubStateChange(false)
                                        onUserInteraction()
                                    }
                                },
                                onDragCancel = {
                                    scrubbingPosMs = null
                                    onScrubStateChange(false)
                                },
                            )
                        },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    val frac = if (duration > 0L) (displayPos.toFloat() / duration).coerceIn(0f, 1f) else 0f
                    val bufFrac = if (duration > 0L) (bufferedPos.toFloat() / duration).coerceIn(frac, 1f) else 0f
                    val trackH = if (scrubbingPosMs != null) 6.dp else 4.dp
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
                                .background(CineArkOnDark.copy(alpha = 0.36f)),
                        )
                    }
                    if (frac > 0f) {
                        Box(
                            Modifier
                                .fillMaxWidth(frac)
                                .height(trackH)
                                .clip(MobileTrackShape)
                                .background(ArkAccentGold),
                        )
                    }
                    if (markIntroOnBar && duration > 0L && controller.introSegments.isNotEmpty()) {
                        ProgressBarIntroMarkers(
                            segments = controller.introSegments,
                            durationMs = duration,
                            modifier = Modifier.fillMaxWidth().height(trackH),
                        )
                    }
                    Box(
                        Modifier
                            .fillMaxWidth(frac.coerceAtLeast(0.005f))
                            .wrapContentWidth(Alignment.End),
                    ) {
                        Box(
                            Modifier
                                .size(if (scrubbingPosMs != null) 16.dp else 12.dp)
                                .clip(CircleShape)
                                .background(Color.White)
                                .border(2.dp, ArkAccentGold, CircleShape),
                        )
                    }
                }
                Text(
                    text = if (duration > 0L) "-${fmtMs(remainMs)}" else "--:--",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.5.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    color = Color.White.copy(alpha = 0.62f),
                )
            }
            // 固定无截断功能行（告别右对齐 LazyRow 截半截字）
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                            .arkInteractive(onClick = { onTogglePlayPause(); onUserInteraction() }),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "暂停" else "播放",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    MobileChromeIcon(
                        icon = Icons.Rounded.Replay10,
                        contentDescription = "快退 10 秒",
                        sizeDp = 34,
                        iconSizeDp = 20,
                        onClick = { onQuickSeekDelta(-10_000L); onUserInteraction() },
                    )
                    MobileChromeIcon(
                        icon = Icons.Rounded.Forward10,
                        contentDescription = "快进 10 秒",
                        sizeDp = 34,
                        iconSizeDp = 20,
                        onClick = { onQuickSeekDelta(10_000L); onUserInteraction() },
                    )
                    if (isLandscape && hasNextEpisode) {
                        MobileChromeIcon(
                            icon = Icons.Rounded.SkipNext,
                            contentDescription = "下一集",
                            sizeDp = 34,
                            iconSizeDp = 20,
                            onClick = { onNextEpisode(); onUserInteraction() },
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 4.dp else 1.dp),
                ) {
                    if (hasEpisodes) {
                        MobileGhostTextAction(
                            label = "选集",
                            onClick = onOpenEpisodes,
                        )
                    }
                    MobileGhostTextAction(
                        label = formatSpeedLabel(speed),
                        onClick = { onOpenPanelTab(OsdPanel.PLAYBACK, PlaybackSubPanel.SPEED) },
                    )
                    MobileGhostTextAction(
                        label = "字幕",
                        activeDot = hasActiveSub,
                        onClick = { onOpenPanelTab(OsdPanel.SUBTITLE, null) },
                    )
                    if (isLandscape) {
                        MobileGhostTextAction(
                            label = "音轨",
                            onClick = { onOpenPanelTab(OsdPanel.AUDIO, null) },
                        )
                    }
                    if (isLandscape) {
                        MobileGhostTextAction(
                            label = "更多",
                            onClick = { onOpenPanelTab(OsdPanel.DANMAKU, null) },
                        )
                    }
                    MobileChromeIcon(
                        icon = Icons.Rounded.ScreenRotation,
                        contentDescription = if (isLandscape) "切换竖屏" else "切换横屏",
                        sizeDp = 34,
                        iconSizeDp = 19,
                        onClick = { onToggleOrientation(); onUserInteraction() },
                    )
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
 * 方案 A 原生手机/平板单列磨砂面板（彻底替代 TV Bento 磁贴）：
 * - 横屏：右侧圆角悬浮抽屉（308dp）；竖屏：底部圆角抽屉（带拖柄条）；
 * - 46dp+ 舒适单列触控行，覆盖字幕、音轨、倍速、弹幕、画幅、版本、片头片尾标记、播放技术信息与影片详情。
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
    var danmakuOn by remember(controller) { mutableStateOf(controller.isDanmakuEnabled()) }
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
            .displayCutoutPadding()
            .padding(end = 12.dp, top = 12.dp, bottom = 12.dp)
            .width(308.dp)
            .fillMaxHeight()
    } else {
        Modifier
            .padding(horizontal = 8.dp)
            .padding(bottom = 8.dp)
            .navigationBarsPadding()
            .fillMaxWidth()
            .wrapContentHeight()
            .heightIn(max = 460.dp)
    }

    Column(
        modifier = modifier
            .then(sizingModifier)
            .clip(panelShape)
            .background(MobileSheetGlassBrush)
            .border(1.dp, CineArkGlassBorder, panelShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        if (!isLandscape) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 8.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(MobileTrackShape)
                    .background(Color.White.copy(alpha = 0.24f)),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MobileSheetTabBarShape)
                .background(Color.Black.copy(alpha = 0.26f))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            MobileSheetTab.entries.forEach { tab ->
                val isSel = tab == selectedTab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                        .clip(MobileSheetTabShape)
                        .background(if (isSel) Color.White.copy(alpha = 0.14f) else Color.Transparent)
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
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                        fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isSel) Color.White else ArkTextSecondary,
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = isLandscape)
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(6.dp),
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
                    MobileSheetSectionLabel("字号大小")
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
                            title = "暂无可用音轨",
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
                    MobileSheetSectionLabel("播放倍速")
                    SPEED_OPTIONS.chunked(3).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            rowItems.forEach { sp ->
                                val isSel = abs(currentSpeed - sp) < 0.02f
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(46.dp)
                                        .clip(MobileSheetRowShape)
                                        .background(
                                            if (isSel) CineArkPrimary.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.05f),
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = if (isSel) ArkAccentGold.copy(alpha = 0.72f) else Color.Transparent,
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
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSel) CineArkGoldLight else Color.White,
                                    )
                                }
                            }
                        }
                    }
                }

                subRoute == PlaybackSubPanel.VERSION -> {
                    MobileSheetSectionLabel("选择视频版本")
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
                            .background(Color.White.copy(alpha = 0.04f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = if (opSeg != null) "片头 ${fmtMs(opSeg.startMs)}–${fmtMs(opSeg.endMs)}" else "片头：未识别",
                            style = MaterialTheme.typography.bodySmall,
                            color = CineArkInfoSoft,
                        )
                        Text(
                            text = if (edSeg != null) "片尾 ${fmtMs(edSeg.startMs)}–${fmtMs(edSeg.endMs)}" else "片尾：未识别",
                            style = MaterialTheme.typography.bodySmall,
                            color = CineArkWarningSoft,
                        )
                    }
                    MobileSheetActionRow(
                        title = "设为片头起点",
                        trailingText = fmtMs(livePosMs),
                        onClick = { onMarkIntroStart(livePosMs, liveDurMs) },
                    )
                    MobileSheetActionRow(
                        title = "设为片头结束",
                        trailingText = fmtMs(livePosMs),
                        accent = CineArkGoldLight,
                        onClick = { onMarkIntroEnd(livePosMs, liveDurMs) },
                    )
                    MobileSheetActionRow(
                        title = "设为片尾开始",
                        trailingText = fmtMs(livePosMs),
                        accent = CineArkWarning,
                        onClick = { onMarkOutroStart(livePosMs, liveDurMs) },
                    )
                    if (hasManual) {
                        MobileSheetActionRow(
                            title = "清除${scopeTag}手动标记",
                            trailingText = "恢复自动",
                            accent = CineArkErrorSoft,
                            onClick = { onClearIntroMark(liveDurMs) },
                        )
                    }
                    MobileSheetBackRow(onClick = { onSubRouteChange(null) })
                }

                else -> {
                    val (dmSub, dmWarn) = formatDanmakuTileStatus(dmState.loading, dmState.count, dmState.message)
                    MobileSheetSectionLabel("详情与播放")
                    MobileSheetActionRow(
                        icon = Icons.Rounded.Info,
                        title = "播放技术信息",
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
                            title = "查看影片详情",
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
                        title = "弹幕显示",
                        trailingText = if (danmakuOn) "已开启" else "已关闭",
                        accent = if (danmakuOn) CineArkGoldLight else ArkTextSecondary,
                        onClick = {
                            danmakuOn = !danmakuOn
                            controller.setDanmakuEnabled(danmakuOn)
                            settingsStore?.setDanmakuEnabled(danmakuOn)
                        },
                    )
                    MobileSheetActionRow(
                        icon = Icons.Rounded.Refresh,
                        title = if (dmState.loading) "弹幕搜索中…" else "重新搜索弹幕",
                        trailingText = dmSub,
                        accent = if (dmWarn) CineArkWarning else CineArkSuccessSoft,
                        onClick = {
                            val queryTitle = session.item.seriesName?.takeIf { it.isNotBlank() } ?: session.item.name
                            val epNum = session.item.indexNumber ?: 1
                            val durMs = (session.item.runTicks ?: 0L) / 10_000L
                            controller.setDanmakuEnabled(true)
                            danmakuOn = true
                            controller.loadDanmaku(
                                animeName = queryTitle,
                                episode = epNum,
                                durationMs = durMs,
                                sourceSetting = settings.danmakuSource,
                                customBaseUrl = settings.danmakuCustomUrl,
                                seasonNumber = session.item.parentIndexNumber,
                                forceRefresh = true,
                                releaseYear = session.item.year,
                            )
                        },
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

@Composable
private fun MobileChromeIcon(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = Color.White.copy(alpha = 0.94f),
    sizeDp: Int = 36,
    iconSizeDp: Int = 20,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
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

@Composable
private fun MobileGhostTextAction(
    label: String,
    activeDot: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(MobilePillShape)
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
            fontWeight = if (activeDot) FontWeight.SemiBold else FontWeight.Medium,
            color = Color.White.copy(alpha = 0.92f),
            maxLines = 1,
        )
        if (activeDot) {
            Box(
                Modifier
                    .size(4.5.dp)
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
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Medium,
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
            .heightIn(min = 46.dp)
            .clip(MobileSheetRowShape)
            .background(if (selected) CineArkPrimary.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.045f))
            .border(
                width = 1.dp,
                color = if (selected) ArkAccentGold.copy(alpha = 0.58f) else Color.Transparent,
                shape = MobileSheetRowShape,
            )
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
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
                            .padding(horizontal = 5.dp, vertical = 1.5.dp),
                    ) {
                        Text(b, fontSize = 9.5.sp, color = CineArkGoldLight, maxLines = 1)
                    }
                }
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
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
                modifier = Modifier.size(18.dp),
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
            .heightIn(min = 46.dp)
            .clip(MobileSheetRowShape)
            .background(Color.White.copy(alpha = 0.045f))
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent.copy(alpha = 0.9f),
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!trailingText.isNullOrBlank()) {
            Text(
                text = trailingText,
                style = MaterialTheme.typography.labelSmall,
                color = if (accent == Color.White) ArkTextSecondary else accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 128.dp),
            )
        }
        if (showChevron) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = ArkTextSecondary,
                modifier = Modifier.size(18.dp),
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
            .background(Color.Black.copy(alpha = 0.24f))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEach { opt ->
            val active = opt == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(MobileSheetTabShape)
                    .background(if (active) ArkFocusBg else Color.Transparent)
                    .arkInteractive(onClick = { onSelect(opt) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = opt,
                    fontSize = 11.5.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    color = if (active) ArkFocusText else CineArkOnDark.copy(alpha = 0.72f),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun MobileSheetBackRow(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(MobileSheetRowShape)
            .background(Color.White.copy(alpha = 0.06f))
            .arkInteractive(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "返回",
            style = MaterialTheme.typography.labelLarge,
            color = CineArkGoldLight,
        )
    }
}
