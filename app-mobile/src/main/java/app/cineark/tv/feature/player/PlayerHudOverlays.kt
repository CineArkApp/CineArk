package app.cineark.tv.feature.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.CineArkPalette
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkInfo
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.CineArkInfoSoft
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkScrimSolid
import app.cineark.tv.core.ui.theme.CineArkWarning
import app.cineark.tv.core.ui.theme.CineArkWarningSoft
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.MediaChapter
import app.cineark.tv.feature.state.PlayerSession
import app.cineark.tv.feature.player.dv.ActiveDvOutputPath
import app.cineark.tv.core.model.DvProfileRisk
import app.cineark.tv.core.model.classifyDvProfileRisk
import app.cineark.tv.core.model.isDolbyVisionRange
import app.cineark.tv.core.model.normalizeDvProfile

private val HudFallbackChipShape = RoundedCornerShape(4.dp)

@Composable
internal fun PlayerInfoHud(
    title: String,
    controller: PlayerController,
    aspectMode: PlayerAspectMode,
    onDismiss: (() -> Unit)? = null,
    session: PlayerSession? = null,
) {
    val stats = controller.mediaStats
    val dm = controller.danmakuState
    val assActive = controller.isAssActive
    val hasVersions = session?.item?.mediaVersions?.isNotEmpty() == true
    val activeVersion = remember(session?.item?.mediaVersions, session?.activeVersionId) {
        session?.activeVersionId?.let { id -> session.item.mediaVersions.firstOrNull { it.id == id } }
            ?: session?.item?.mediaVersions?.firstOrNull()
    }
    val effectiveVideoRange = if (hasVersions) activeVersion?.videoRange else session?.item?.videoRange
    val serverDvProfile = if (hasVersions) activeVersion?.dvProfile else session?.item?.dvProfile
    val effectiveDvProfile = normalizeDvProfile(serverDvProfile) ?: normalizeDvProfile(stats.dvProfile)
    val hudVideoCodec = formatHudVideoCodec(stats, serverDvProfile)
    val dvPath = stats.dvRuntimeState.activePath
    val showFallbackChip = (stats.dvFallbackActive || dvPath == ActiveDvOutputPath.FALLBACK_HDR10) && (
        effectiveDvProfile != null ||
            isDolbyVisionRange(effectiveVideoRange) ||
            isDolbyVisionCodecLabel(stats.videoCodec) ||
            dvPath == ActiveDvOutputPath.FALLBACK_HDR10
        )
    val hudHeaderChip: Triple<String, Color, Color>? = when {
        dvPath == ActiveDvOutputPath.CONVERTED_P81 ->
            Triple("已转 P8.1", CineArkInfo.copy(alpha = 0.20f), CineArkInfoSoft)
        dvPath == ActiveDvOutputPath.CONVERTED_HDR10 ->
            Triple("已转 HDR10", CineArkWarning.copy(alpha = 0.18f), CineArkWarningSoft)
        showFallbackChip ->
            Triple("已降级基础层", CineArkWarning.copy(alpha = 0.18f), CineArkWarningSoft)
        else -> null
    }
    val baseCodecName = stats.videoBaseCodec ?: "HEVC"
    val dvCompatSummary = stats.dvRuntimeState.formatHudSummary(baseCodecName)
        ?: if (showFallbackChip) "MediaCodec $baseCodecName 硬解（DV 降级）" else null
    val dvCompatColor = if (dvPath == ActiveDvOutputPath.CONVERTED_P81) CineArkInfoSoft else CineArkWarningSoft
    val subStatus = when {
        controller.selectedSubtitleTrackIndex() == null -> "已关闭"
        assActive -> "libass (ass-media 0.5.1)"
        else -> "ExoPlayer 内置"
    }
    val resText = if (stats.videoWidth > 0 && stats.videoHeight > 0) "${stats.videoWidth}×${stats.videoHeight}" else "读取中…"
    val fpsText = if (stats.videoFps > 0f) " · %.2f fps".format(stats.videoFps) else ""
    val videoLine = listOfNotNull(resText, hudVideoCodec).joinToString(" · ") + fpsText
    val videoValueColor = when {
        dvPath == ActiveDvOutputPath.CONVERTED_P81 -> CineArkInfoSoft
        dvPath == ActiveDvOutputPath.CONVERTED_HDR10 || showFallbackChip -> CineArkWarningSoft
        classifyDvProfileRisk(effectiveDvProfile) == DvProfileRisk.WARN -> CineArkWarningSoft
        else -> OsdTextPrimary
    }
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
    val danmakuLine = when {
        !controller.isDanmakuEnabled() -> "已关闭"
        dm.loading -> "搜索中…"
        dm.count > 0 -> "已加载 ${dm.count} 条"
        else -> "无匹配弹幕"
    }

    val profile = LocalArkUiProfile.current
    Column(
        modifier = Modifier
            .widthIn(max = if (profile.isMobileLayout && profile.isLandscape) 300.dp else 360.dp)
            .clip(PlayerCardShape14)
            .background(CineArkPalette.MobilePlayerChrome.HudCardBg)
            .border(1.dp, Color.White.copy(alpha = 0.14f), PlayerCardShape14)
            .then(
                if (onDismiss != null) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    )
                } else Modifier,
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("播放信息", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = OsdAccentGold)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (hudHeaderChip != null) {
                    val (chipText, chipBg, chipColor) = hudHeaderChip
                    Box(
                        modifier = Modifier
                            .clip(HudFallbackChipShape)
                            .background(chipBg)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = chipText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = chipColor,
                            maxLines = 1,
                        )
                    }
                }
                Text("点击收起", style = MaterialTheme.typography.labelSmall, color = OsdTextSecondary)
            }
        }
        val infoScrollState = rememberScrollState()
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(infoScrollState),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                InfoHudRow("片名", title)
                InfoHudRow("视频", videoLine, valueColor = videoValueColor)
                if (dvCompatSummary != null) {
                    InfoHudRow("杜比兼容", dvCompatSummary, valueColor = dvCompatColor)
                }
                InfoHudRow("音频", audioLine)
                InfoHudRow("音频输出", stats.audioOutputSummary)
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
            if (infoScrollState.canScrollForward) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(14.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, CineArkPalette.MobilePlayerChrome.HudCardBg),
                            ),
                        ),
                )
            }
        }
    }
}

@Composable
internal fun InfoHudRow(label: String, value: String, valueColor: Color = OsdTextPrimary) {
    val rowStyle = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 14.5.sp)
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, style = rowStyle, color = OsdTextSecondary, maxLines = 1, modifier = Modifier.width(68.dp))
        Text(
            value,
            style = rowStyle,
            color = valueColor,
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
    chapters: List<MediaChapter> = emptyList(),
) {
    val displayChapters = remember(chapters, totalDurMs) {
        if (hasNavigableChapters(chapters)) buildDisplayChapters(chapters, totalDurMs) else emptyList()
    }
    val activeChapterTitle = remember(displayChapters, previewPosMs) {
        val idx = resolveActiveChapterIndex(displayChapters, previewPosMs)
        displayChapters.getOrNull(idx)?.title
    }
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
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(PlayerSeekThumbScrimBrush)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (!activeChapterTitle.isNullOrBlank()) {
                            Text(
                                text = activeChapterTitle,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = CineArkGoldLight,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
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
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            deltaText,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                        if (!activeChapterTitle.isNullOrBlank()) {
                            Text(
                                text = activeChapterTitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = CineArkGoldLight,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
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
                .displayCutoutPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                fmtMs(previewPosMs),
                style = MaterialTheme.typography.labelLarge,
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
                if (chapters.isNotEmpty()) {
                    ProgressBarChapterMarkers(chapters, totalDurMs, Modifier.fillMaxWidth().height(6.dp))
                }
                Box(Modifier.fillMaxWidth(targetFrac.coerceAtLeast(0.004f)).wrapContentWidth(Alignment.End)) {
                    Box(Modifier.width(3.dp).height(18.dp).background(Color.White))
                }
            }
            val remain = (totalDurMs - previewPosMs).coerceAtLeast(0L)
            Text(
                "-${fmtMs(remain)}",
                style = MaterialTheme.typography.labelLarge,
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
    val stats = controller.mediaStats
    val videoAspect = if (stats.videoWidth > 0 && stats.videoHeight > 0) {
        (stats.videoWidth.toFloat() / stats.videoHeight.toFloat()).coerceIn(1.25f, 2.39f)
    } else {
        16f / 9f
    }
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val containerAspect = if (maxHeight > 0.dp) maxWidth / maxHeight else 16f / 9f
        val isPortraitFit = maxHeight > maxWidth && videoAspect >= containerAspect
        // 按视频实际宽高比将弹幕精确裁剪在居中画面区域内：竖屏不溢出上下黑边、超宽横屏不漂入左右柱状黑边；
        // 竖屏 FIT 模式下进一步限制弹幕仅占用视频条上半 55%，避免满屏弹幕压住下方字幕与画面主体。
        val fittedModifier = if (videoAspect >= containerAspect) {
            Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .aspectRatio(videoAspect)
        } else {
            Modifier
                .align(Alignment.Center)
                .fillMaxHeight()
                .aspectRatio(videoAspect)
        }
        Box(modifier = fittedModifier) {
            Canvas(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .then(if (isPortraitFit) Modifier.fillMaxHeight(0.55f) else Modifier.fillMaxHeight())
                    .padding(top = 6.dp)
                    .clipToBounds(),
            ) {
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
    }
}
