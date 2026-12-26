package app.cineark.tv.feature.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.CineArkBorderSubtle
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkScrimSolid
import app.cineark.tv.feature.intro.IntroSegment
import app.cineark.tv.feature.server.LibraryItem
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay

private val PlayerTrackShape3 = RoundedCornerShape(3.dp)
private val PlayerThumbShape10 = RoundedCornerShape(10.dp)
private val PlayerCardShape14 = RoundedCornerShape(14.dp)
private val PlayerCardShape16 = RoundedCornerShape(16.dp)
private val PlayerCardShape18 = RoundedCornerShape(18.dp)
private val PlayerLoadingScrimBrush = Brush.verticalGradient(
    colors = listOf(CineArkScrimSolid.copy(alpha = 0.60f), CineArkScrimSolid.copy(alpha = 0.80f)),
)
private val PlayerSeekThumbScrimBrush = Brush.verticalGradient(
    listOf(Color.Transparent, CineArkScrimSolid.copy(alpha = 0.85f)),
)
private val PlayerSeekBarScrimBrush = Brush.verticalGradient(
    colors = listOf(Color.Transparent, CineArkScrimSolid.copy(alpha = 0.90f)),
)

/** 启动/二次缓冲遮罩。 */
@Composable
internal fun PlayerLoadingOverlay(
    title: String,
    subtitle: String,
    backdropUrl: String?,
    fullCover: Boolean,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (fullCover) {
            Box(Modifier.fillMaxSize().background(ArkBgDeep))
            if (!backdropUrl.isNullOrBlank()) {
                AsyncImage(
                    model = backdropUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().alpha(0.24f),
                )
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(PlayerLoadingScrimBrush),
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(44.dp))
                Text(
                    text = title.ifBlank { "正在播放" },
                    style = MaterialTheme.typography.titleLarge,
                    color = OsdTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 64.dp),
                )
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = OsdTextSecondary)
            }
        } else {
            Row(
                modifier = Modifier
                    .clip(PlayerPillShape)
                    .background(CineArkGlassFillStrong)
                    .border(1.dp, CineArkGlassBorder, PlayerPillShape)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp, modifier = Modifier.size(20.dp))
                Text(subtitle, style = MaterialTheme.typography.labelLarge, color = OsdTextPrimary)
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun PlayerErrorOverlay(
    errorMessage: String,
    onRetry: () -> Unit,
    onRetryFfmpeg: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val retryFocus = remember { FocusRequester() }
    LaunchedEffect(profile.isTv) {
        if (profile.isTv) runCatching { retryFocus.requestFocus() }
    }
    Column(
        modifier = modifier
            .then(
                if (profile.isTv) {
                    Modifier.widthIn(min = 380.dp, max = 560.dp)
                } else {
                    Modifier.fillMaxWidth(0.90f).widthIn(max = 460.dp)
                },
            )
            .clip(PlayerCardShape18)
            .background(CineArkGlassFillStrong)
            .border(1.dp, CineArkGlassBorder, PlayerCardShape18)
            .padding(horizontal = if (profile.isTv) 28.dp else 20.dp, vertical = if (profile.isTv) 24.dp else 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("播放失败", style = MaterialTheme.typography.titleLarge, color = Color.White)
        Text(
            errorMessage,
            style = MaterialTheme.typography.bodySmall,
            color = OsdTextSecondary,
            maxLines = if (profile.isTv) 4 else 6,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PlayerPillButton(label = "重试", icon = Icons.Rounded.Refresh, focusRequester = retryFocus, onClick = onRetry)
            PlayerPillButton(label = "FFmpeg 重试", onClick = onRetryFfmpeg)
            PlayerPillButton(label = "返回", onClick = onBack)
        }
    }
}

@Composable
private fun PlayerPillButton(
    label: String,
    icon: ImageVector? = null,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = PlayerFocusScaleSpec,
        label = "playerPillScale",
    )
    Row(
        modifier = Modifier
            .height(36.dp)
            .widthIn(min = 88.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(PlayerPillShape)
            .background(if (focused) OsdCircleFocus else Color.White.copy(alpha = 0.16f))
            .border(
                width = if (focused) 0.dp else 1.dp,
                color = if (focused) Color.Transparent else Color.White.copy(alpha = 0.22f),
                shape = PlayerPillShape,
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (focused) OsdCircleIconOnFocus else Color.White,
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
            color = if (focused) OsdCircleIconOnFocus else Color.White,
        )
    }
}

@Composable
internal fun SkipIntroFloatingPill(
    label: String,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
    onDismiss: () -> Unit,
    onOpenOsd: () -> Unit,
    onToggleHud: () -> Unit,
    onSeekStep: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = PlayerFocusScaleSpec,
        label = "skipPillScale",
    )
    Row(
        modifier = modifier
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(PlayerPillShape)
            .background(if (focused) OsdCircleFocus else CineArkGlassFillStrong)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) Color.White else CineArkBorderSubtle,
                shape = PlayerPillShape,
            )
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionDown -> { onOpenOsd(); true }
                    Key.DirectionUp -> { onToggleHud(); true }
                    Key.DirectionLeft -> { onSeekStep(-1); true }
                    Key.DirectionRight -> { onSeekStep(1); true }
                    Key.Escape -> { onDismiss(); true }
                    else -> false
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .focusable()
            .height(34.dp)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.SkipNext,
            contentDescription = null,
            tint = if (focused) OsdCircleIconOnFocus else Color.White,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) OsdCircleIconOnFocus else Color.White,
            maxLines = 1,
        )
    }
}

@Composable
internal fun NextEpisodeCountdownCard(
    nextEpisode: LibraryItem,
    countdownSec: Int,
    onPlayNow: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val playNowFocus = remember { FocusRequester() }
    LaunchedEffect(profile.isTv) {
        if (profile.isTv) {
            delay(32)
            runCatching { playNowFocus.requestFocus() }
        }
    }
    Column(
        modifier = modifier
            .then(
                if (profile.isTv) {
                    Modifier.width(310.dp)
                } else {
                    Modifier.fillMaxWidth(0.88f).widthIn(max = 310.dp)
                },
            )
            .clip(PlayerCardShape16)
            .background(CineArkGlassFillStrong)
            .border(1.dp, CineArkGlassBorder, PlayerCardShape16)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("${countdownSec}s 后播放下一集", style = MaterialTheme.typography.labelMedium, color = OsdAccentGold)
        val epPrefix = nextEpisode.indexNumber?.let { "第 $it 集" } ?: "下一集"
        Text(
            text = "$epPrefix · ${nextEpisode.name}",
            style = MaterialTheme.typography.titleSmall,
            color = OsdTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PlayerPillButton(label = "立即播放", icon = Icons.Rounded.PlayArrow, focusRequester = playNowFocus, onClick = onPlayNow)
            PlayerPillButton(label = "取消", onClick = onCancel)
        }
    }
}

@Composable
internal fun PlayerInfoHud(
    title: String,
    controller: PlayerController,
    aspectMode: PlayerAspectMode,
    displayRefreshRateHz: Float = 0f,
    isMobileTouch: Boolean = false,
    onDismiss: (() -> Unit)? = null,
) {
    val stats = controller.mediaStats
    val dm = controller.danmakuState
    val assActive = controller.isAssActive
    val subStatus = when {
        controller.selectedSubtitleTrackIndex() == null -> "已关闭"
        assActive -> "libass (ass-media 0.5.1)"
        else -> "ExoPlayer 内置"
    }
    val resText = if (stats.videoWidth > 0 && stats.videoHeight > 0) "${stats.videoWidth}×${stats.videoHeight}" else "读取中…"
    val fpsText = if (stats.videoFps > 0f) " · %.2f fps".format(stats.videoFps) else ""
    val displayHzLabel = formatRefreshRateLabel(displayRefreshRateHz)
    val displayHzText = if (displayHzLabel.isNotEmpty()) " · 屏幕 $displayHzLabel" else ""
    val videoLine = listOfNotNull(resText, stats.videoCodec).joinToString(" · ") + fpsText + displayHzText
    val audioLine = listOfNotNull(
        stats.audioLanguage,
        stats.audioCodec,
        formatChannelLayout(stats.audioChannels),
        stats.audioSampleRate.takeIf { it > 0 }?.let { "${it / 1000} kHz" },
    ).joinToString(" · ").ifBlank { "无音轨 / 读取中" }
    val streamLine = buildString {
        append(if (stats.directPlay) "DirectPlay 直连" else "HLS 转码串流")
        if (stats.streamContainer.isNotBlank()) append(" · ${stats.streamContainer.uppercase()}")
    }
    val decoderLine = if (stats.usingFfmpegAudio) "FFmpeg 软解" else "MediaCodec 硬解"
    val danmakuLine = when {
        !controller.isDanmakuEnabled() -> "已关闭"
        dm.loading -> "搜索中…"
        dm.count > 0 -> "已加载 ${dm.count} 条"
        else -> "无匹配弹幕"
    }

    Column(
        modifier = Modifier
            .then(if (isMobileTouch) Modifier.widthIn(max = 316.dp) else Modifier.width(340.dp))
            .clip(PlayerCardShape14)
            .background(CineArkGlassFillStrong)
            .border(1.dp, CineArkGlassHighlight, PlayerCardShape14)
            .then(
                if (isMobileTouch && onDismiss != null) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    )
                } else Modifier,
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("播放信息", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = OsdAccentGold)
            if (isMobileTouch) {
                Text("点击收起", style = MaterialTheme.typography.labelSmall, color = OsdTextSecondary)
            }
        }
        InfoHudRow("片名", title)
        InfoHudRow("视频", videoLine)
        InfoHudRow("音频", audioLine)
        InfoHudRow("解码", decoderLine)
        InfoHudRow("串流", streamLine)
        InfoHudRow(
            "缓冲 / 速率",
            buildString {
                append(
                    formatBufferHudText(
                        bufferedAheadMs = controller.bufferedAheadMs,
                        downloadBytesPerSec = controller.downloadBytesPerSec,
                        readAheadMb = controller.activeReadAheadMb,
                    ),
                )
                if (controller.isNextEpisodePreloaded) {
                    append(" · 下集已预载")
                }
            },
        )
        InfoHudRow("字幕", subStatus)
        InfoHudRow("片头片尾", formatIntroHudText(controller.introSegments))
        InfoHudRow("弹幕", danmakuLine)
        InfoHudRow("倍速 / 画幅", "${formatSpeedLabel(controller.playbackSpeed)} · ${aspectMode.label}")
    }
}

@Composable
private fun InfoHudRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = OsdTextSecondary, modifier = Modifier.width(72.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            color = OsdTextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
internal fun SeekPreviewHud(
    currentPosMs: Long,
    previewPosMs: Long,
    totalDurMs: Long,
    deltaMs: Long,
    delayLabel: String,
    introSegments: List<IntroSegment>,
    previewBitmap: ImageBitmap? = null,
    isMobileTouch: Boolean = false,
) {
    Box(Modifier.fillMaxSize()) {
        val abs = kotlin.math.abs(deltaMs) / 1000
        val sign = when {
            abs == 0L -> ""
            deltaMs > 0 -> "+"
            else -> "-"
        }
        val deltaText = "$sign${abs / 60}:${"%02d".format(abs % 60)}"
        Column(
            Modifier
                .align(if (previewBitmap != null) Alignment.BottomCenter else Alignment.Center)
                .padding(bottom = if (previewBitmap != null) 76.dp else 0.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (previewBitmap != null) {
                Box(
                    Modifier
                        .width(240.dp)
                        .height(135.dp)
                        .clip(PlayerThumbShape10)
                        .background(Color.Black)
                        .border(2.dp, ArkAccentGold.copy(alpha = 0.85f), PlayerThumbShape10),
                ) {
                    Image(
                        bitmap = previewBitmap,
                        contentDescription = "快进预览",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(PlayerSeekThumbScrimBrush)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = fmtMs(previewPosMs),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                            )
                            Text(
                                text = deltaText,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = CineArkGoldLight,
                            )
                        }
                    }
                }
            } else {
                Box(
                    Modifier
                        .size(74.dp)
                        .clip(CircleShape)
                        .background(CineArkGlassFillStrong)
                        .border(1.dp, CineArkGlassBorderStrong, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (deltaMs >= 0) Icons.Rounded.FastForward else Icons.Rounded.FastRewind,
                        contentDescription = if (deltaMs >= 0) "快进" else "快退",
                        tint = Color.White,
                        modifier = Modifier.size(38.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .clip(PlayerPillShape)
                        .background(CineArkScrimSolid.copy(alpha = 0.85f))
                        .border(1.dp, CineArkGlassHighlight, PlayerPillShape)
                        .padding(horizontal = 20.dp, vertical = 7.dp),
                ) {
                    Text(
                        deltaText,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                }
            }
            if (delayLabel.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier
                        .clip(PlayerPillShape)
                        .background(CineArkScrimSolid.copy(alpha = 0.76f))
                        .border(1.dp, CineArkGlassBorder, PlayerPillShape)
                        .padding(horizontal = 16.dp, vertical = 5.dp),
                ) {
                    Text(delayLabel, style = MaterialTheme.typography.bodySmall, color = ArkTextPrimary)
                }
            }
        }
        val curFrac = (currentPosMs.toFloat() / totalDurMs).coerceIn(0f, 1f)
        val targetFrac = (previewPosMs.toFloat() / totalDurMs).coerceIn(0f, 1f)
        val minFrac = minOf(curFrac, targetFrac)
        val maxFrac = maxOf(curFrac, targetFrac)
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(PlayerSeekBarScrimBrush)
                .then(if (isMobileTouch) Modifier.displayCutoutPadding().navigationBarsPadding() else Modifier)
                .padding(horizontal = if (isMobileTouch) 20.dp else 48.dp, vertical = if (isMobileTouch) 16.dp else 26.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                fmtMs(previewPosMs),
                style = if (isMobileTouch) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodySmall,
                color = Color.White,
            )
            Box(Modifier.weight(1f).height(20.dp), contentAlignment = Alignment.CenterStart) {
                Box(Modifier.fillMaxWidth().height(6.dp).clip(PlayerTrackShape3).background(CineArkGlassBorder))
                if (maxFrac > 0f) {
                    Box(Modifier.fillMaxWidth(maxFrac).height(6.dp).clip(PlayerTrackShape3).background(CineArkOnDark.copy(alpha = 0.50f)))
                }
                if (minFrac > 0f) {
                    Box(Modifier.fillMaxWidth(minFrac).height(6.dp).clip(PlayerTrackShape3).background(ArkAccentGold))
                }
                if (introSegments.isNotEmpty()) {
                    ProgressBarIntroMarkers(introSegments, totalDurMs, Modifier.fillMaxWidth().height(6.dp))
                }
                Box(Modifier.fillMaxWidth(targetFrac.coerceAtLeast(0.004f)).wrapContentWidth(Alignment.End)) {
                    Box(Modifier.width(3.dp).height(18.dp).background(Color.White))
                }
            }
            val remain = (totalDurMs - previewPosMs).coerceAtLeast(0L)
            Text(
                "-${fmtMs(remain)}",
                style = if (isMobileTouch) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodySmall,
                color = OsdTextSecondary,
            )
        }
    }
}

@Composable
internal fun DanmakuOverlay(controller: PlayerController) {
    val paint = remember {
        android.graphics.Paint().apply {
            isAntiAlias = true
            setShadowLayer(4f, 2f, 2f, android.graphics.Color.BLACK)
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width.toInt()
        val h = size.height.toInt()
        if (w > 0 && h > 0) controller.setCanvasSize(w, h)
        val ops = controller.drawOps
        if (ops.isEmpty()) return@Canvas
        val opacity = controller.opacity
        val nativeCanvas = drawContext.canvas.nativeCanvas
        var lastTextSize = 0f
        for (i in ops.indices) {
            val op = ops[i]
            val alpha = (android.graphics.Color.alpha(op.color) * opacity).toInt().coerceIn(0, 255)
            paint.color = android.graphics.Color.argb(
                alpha,
                android.graphics.Color.red(op.color),
                android.graphics.Color.green(op.color),
                android.graphics.Color.blue(op.color),
            )
            if (op.size != lastTextSize) {
                lastTextSize = op.size
                paint.textSize = op.size
                paint.setShadowLayer((op.size * 0.08f).coerceIn(2f, 6f), 2f, 2f, android.graphics.Color.BLACK)
            }
            nativeCanvas.drawText(op.text, op.x, op.y, paint)
        }
    }
}
