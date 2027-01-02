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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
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

private val HudFallbackChipShape = RoundedCornerShape(4.dp)
private val HudFlushTopStartShape = RoundedCornerShape(bottomEnd = 12.dp)
private val HudFlushStartShape = RoundedCornerShape(topEnd = 12.dp, bottomEnd = 12.dp)

private fun Modifier.drawMobileFlushHudBorder(
    color: Color,
    isFlushTop: Boolean,
    cornerRadius: Dp = 12.dp,
    strokeWidth: Dp = 1.dp,
): Modifier = drawWithContent {
    drawContent()
    val strokePx = strokeWidth.toPx()
    val half = strokePx / 2f
    val r = cornerRadius.toPx().coerceAtMost(minOf(size.width, size.height) / 2f)
    val path = Path().apply {
        if (isFlushTop) {
            moveTo(size.width - half, 0f)
            lineTo(size.width - half, size.height - r)
            arcTo(
                rect = Rect(
                    left = size.width - 2f * r + half,
                    top = size.height - 2f * r + half,
                    right = size.width - half,
                    bottom = size.height - half,
                ),
                startAngleDegrees = 0f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false,
            )
            lineTo(0f, size.height - half)
        } else {
            moveTo(0f, half)
            lineTo(size.width - r, half)
            arcTo(
                rect = Rect(
                    left = size.width - 2f * r + half,
                    top = half,
                    right = size.width - half,
                    bottom = 2f * r - half,
                ),
                startAngleDegrees = -90f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false,
            )
            lineTo(size.width - half, size.height - r)
            arcTo(
                rect = Rect(
                    left = size.width - 2f * r + half,
                    top = size.height - 2f * r + half,
                    right = size.width - half,
                    bottom = size.height - half,
                ),
                startAngleDegrees = 0f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false,
            )
            lineTo(0f, size.height - half)
        }
    }
    drawPath(path = path, color = color, style = Stroke(width = strokePx))
}

@Composable
internal fun PlayerInfoHud(
    controller: PlayerController,
    displayOutputInfo: PlayerDisplayOutputInfo = PlayerDisplayOutputInfo(),
    isFlushTop: Boolean = true,
    onDismiss: (() -> Unit)? = null,
    session: PlayerSession? = null,
) {
    val stats = controller.mediaStats
    val tracksRev = controller.tracksRevision
    val hasVersions = session?.item?.mediaVersions?.isNotEmpty() == true
    val activeVersion = remember(session?.item?.mediaVersions, session?.activeVersionId) {
        session?.activeVersionId?.let { id -> session.item.mediaVersions.firstOrNull { it.id == id } }
            ?: session?.item?.mediaVersions?.firstOrNull()
    }
    val selectedAudioIndex = remember(tracksRev, controller) { controller.selectedAudioTrackIndex() }
    val model = buildPlayerInfoHudModel(
        stats = stats,
        activeVersion = activeVersion,
        itemVideoRange = session?.item?.videoRange,
        itemDvProfile = session?.item?.dvProfile,
        hasVersions = hasVersions,
        serverName = session?.server?.name,
        streamUrl = session?.playSource?.streamUrl,
        resolvedStreamUrl = controller.resolvedStreamUrl,
        effectiveStreamBitrateBps = controller.effectiveStreamBitrateBps,
        droppedVideoFrames = controller.droppedVideoFrames,
        bufferedAheadMs = controller.bufferedAheadMs,
        downloadBytesPerSec = controller.downloadBytesPerSec,
        isNextEpisodePreloaded = controller.isNextEpisodePreloaded,
        displayOutputInfo = displayOutputInfo,
        selectedAudioTrackIndex = selectedAudioIndex,
    )

    val profile = LocalArkUiProfile.current
    val cfg = LocalConfiguration.current
    val cardShape = if (isFlushTop) HudFlushTopStartShape else HudFlushStartShape
    val innerCutoutSides = if (isFlushTop) {
        WindowInsetsSides.Start + WindowInsetsSides.Top
    } else {
        WindowInsetsSides.Start
    }
    val isCompactLandscape = profile.isMobileLayout && profile.isLandscape
    // 横屏按半屏宽度扣减居中播放圆徽半径（32dp）与安全间距（12dp）自适应上限，杜绝 360dp×792dp 手机上与居中播放键重叠。
    val maxCardWidth = if (isCompactLandscape) {
        ((cfg.screenWidthDp / 2f) - 44f).coerceIn(280f, 384f).dp
    } else {
        360.dp
    }
    Column(
        modifier = Modifier
            .testTag("player_info_hud")
            .widthIn(max = maxCardWidth)
            .clip(cardShape)
            .background(CineArkPalette.MobilePlayerChrome.HudCardBg)
            .drawMobileFlushHudBorder(
                color = Color.White.copy(alpha = 0.14f),
                isFlushTop = isFlushTop,
                cornerRadius = 12.dp,
                strokeWidth = 1.dp,
            )
            .then(
                if (onDismiss != null) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    )
                } else Modifier,
            )
            // 挖孔安全区放到玻璃底内侧：底色与底边真正延展至屏幕 x=0 / y=0 无黑缝，文字内容自动避开摄像头挖孔。
            .windowInsetsPadding(WindowInsets.displayCutout.only(innerCutoutSides))
            .padding(
                start = if (isCompactLandscape) 10.dp else 12.dp,
                end = if (isCompactLandscape) 12.dp else 14.dp,
                top = 7.dp,
                bottom = 7.dp,
            ),
        verticalArrangement = Arrangement.spacedBy(2.5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                "播放信息",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = OsdAccentGold,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                model.headerBadge?.let { badge ->
                    val (chipBg, chipColor) = when (badge.tone) {
                        HudTextTone.INFO -> CineArkInfo.copy(alpha = 0.20f) to CineArkInfoSoft
                        HudTextTone.WARNING -> CineArkWarning.copy(alpha = 0.18f) to CineArkWarningSoft
                        HudTextTone.PRIMARY -> CineArkGlassHighlight to OsdTextPrimary
                    }
                    Box(
                        modifier = Modifier
                            .clip(HudFallbackChipShape)
                            .background(chipBg)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = badge.text,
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
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                model.rows.forEach { row ->
                    InfoHudRow(row = row, compact = isCompactLandscape)
                }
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
internal fun InfoHudRow(row: PlayerInfoHudRow, compact: Boolean = false) {
    val rowStyle = MaterialTheme.typography.bodySmall.copy(
        fontSize = if (compact) 10.5.sp else 11.5.sp,
        lineHeight = if (compact) 13.5.sp else 14.sp,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.None,
        ),
    )
    val annotated = buildAnnotatedString {
        row.segments.forEach { seg ->
            val segColor = when (seg.tone) {
                HudTextTone.PRIMARY -> OsdTextPrimary
                HudTextTone.INFO -> CineArkInfoSoft
                HudTextTone.WARNING -> CineArkWarningSoft
            }
            withStyle(SpanStyle(color = segColor)) {
                append(seg.text)
            }
        }
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp),
    ) {
        Text(
            row.label,
            style = rowStyle,
            color = OsdTextSecondary,
            maxLines = 1,
            modifier = Modifier
                .width(if (compact) 30.dp else 36.dp)
                .alignByBaseline(),
        )
        Text(
            text = annotated,
            style = rowStyle,
            maxLines = row.maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .alignByBaseline(),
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
