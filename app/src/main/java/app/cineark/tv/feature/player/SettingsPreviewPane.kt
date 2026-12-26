package app.cineark.tv.feature.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveShouldShowDisplayRefreshRate
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.CardFocusRing
import app.cineark.tv.core.ui.theme.CineArkAccent
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPalette
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkScrimMedium
import app.cineark.tv.core.ui.theme.CineArkSuccess
import app.cineark.tv.core.ui.theme.CineArkTextBody

private val PreviewCardShape16 = RoundedCornerShape(16.dp)
private val PreviewStageShape12 = RoundedCornerShape(12.dp)
private val PreviewFrameShape10 = RoundedCornerShape(10.dp)
private val PreviewPillShape9 = RoundedCornerShape(9.dp)
private val PreviewInnerShape8 = RoundedCornerShape(8.dp)
private val PreviewTagShape7 = RoundedCornerShape(7.dp)
private val PreviewChipShape6 = RoundedCornerShape(6.dp)
private val PreviewBadgeShape5 = RoundedCornerShape(5.dp)
private val PreviewMiniShape4 = RoundedCornerShape(4.dp)
private val PreviewBarShape3 = RoundedCornerShape(3.dp)

private val PreviewBorderBrush = Brush.linearGradient(
    colors = listOf(CineArkGoldLight, CardFocusRing, CineArkAccent),
)
private val PreviewPosterBrush = Brush.linearGradient(
    colors = listOf(
        CineArkPalette.PreviewStage.PosterTop,
        CineArkPalette.PreviewStage.PosterMid,
        CineArkPalette.PreviewStage.PosterBottom,
    ),
)
private val PreviewUnwatchedBadgeBrush = Brush.horizontalGradient(
    colors = listOf(CineArkGoldLight, CineArkPrimary),
)
private val PreviewSubtitleBgBrush = Brush.verticalGradient(
    colors = listOf(
        CineArkPalette.PreviewStage.BackdropTop,
        CineArkPalette.PreviewStage.BackdropMid,
        CineArkPalette.PreviewStage.BackdropBottom,
    ),
)
private val PreviewTimelineBgBrush = Brush.verticalGradient(
    colors = listOf(
        CineArkPalette.PreviewStage.TimelineTop,
        CineArkPalette.PreviewStage.TimelineMid,
        CineArkBg,
    ),
)
private val PreviewDanmakuBgBrush = Brush.verticalGradient(
    colors = listOf(
        CineArkPalette.PreviewStage.DanmakuTop,
        CineArkPalette.PreviewStage.DanmakuMid,
        CineArkBg,
    ),
)
private val PreviewSubtitleShadow = Shadow(
    color = Color.Black,
    offset = Offset(0f, 1.5f),
    blurRadius = 3f,
)

/** 右侧实时视觉预览 + 聚焦设置项说明舞台（纯展示，不可聚焦）。 */
@Composable
internal fun SettingsRightStage(
    category: SettingsCategory,
    settings: AppSettingsStore.Settings,
    inspector: SettingInspectorInfo,
    tmdbStatus: String?,
    cacheStatus: String?,
    backupStatus: String?,
    updateStatus: String?,
    localBackupExists: Boolean,
    modifier: Modifier = Modifier,
) {
    val stageTintState = animateColorAsState(
        targetValue = category.accent.copy(alpha = 0.16f),
        animationSpec = tween(260),
        label = "previewStageTint",
    )
    Column(
        modifier = modifier.fillMaxHeight(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 顶部：分类专属实时视觉预览卡
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(PreviewCardShape16)
                .drawBehind {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(stageTintState.value, SettingsDeckPalette.StageBg, SettingsDeckPalette.StageBg),
                        ),
                    )
                }
                .border(1.dp, SettingsDeckPalette.CardBorder, PreviewCardShape16)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(category.accent),
                )
                Text(
                    text = previewStageTitle(category),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = SettingsDeckPalette.TextPrimary.copy(alpha = 0.90f),
                )
            }
            when (category) {
                SettingsCategory.DisplayVisual -> PosterCardPreview(settings, category.accent)
                SettingsCategory.PlaybackDecode -> SubtitleFramePreview(settings)
                SettingsCategory.ControlsSkip -> PlaybackTimelinePreview(settings)
                SettingsCategory.Danmaku -> DanmakuCanvasPreview(settings, category.accent)
                SettingsCategory.LibraryServices -> LibraryTelemetryPreview(settings, tmdbStatus, category.accent)
                SettingsCategory.DataAbout -> DataHealthPreview(
                    cacheStatus = cacheStatus,
                    backupStatus = backupStatus,
                    updateStatus = updateStatus,
                    localBackupExists = localBackupExists,
                    accent = category.accent,
                )
            }
        }

        // 底部：当前聚焦设置项动态说明卡
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(PreviewCardShape16)
                .background(SettingsDeckPalette.CardBg)
                .border(1.dp, SettingsDeckPalette.CardBorder, PreviewCardShape16)
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .clip(PreviewChipShape6)
                        .background(category.accent.copy(alpha = 0.14f))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = inspector.section,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = category.accent,
                        maxLines = 1,
                    )
                }
                Text(
                    text = inspector.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = SettingsDeckPalette.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = inspector.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = SettingsDeckPalette.TextSecondary,
                    lineHeight = 18.sp,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!inspector.valueBadge.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "当前",
                            style = MaterialTheme.typography.labelSmall,
                            color = SettingsDeckPalette.TextMuted,
                        )
                        Box(
                            modifier = Modifier
                                .clip(PreviewChipShape6)
                                .background(SettingsDeckPalette.ChipBg)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = inspector.valueBadge,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = SettingsDeckPalette.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Text(
                    text = inspector.hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = SettingsDeckPalette.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun previewStageTitle(category: SettingsCategory): String = when (category) {
    SettingsCategory.DisplayVisual -> "实时视觉预览"
    SettingsCategory.PlaybackDecode -> "字幕实景预览"
    SettingsCategory.ControlsSkip -> "播控进度预览"
    SettingsCategory.Danmaku -> "弹幕画布预览"
    SettingsCategory.LibraryServices -> "服务连接概览"
    SettingsCategory.DataAbout -> "系统与数据状态"
}

@Composable
private fun PosterCardPreview(
    settings: AppSettingsStore.Settings,
    accent: Color,
) {
    val cardWidth = if (settings.landscapePoster) 158.dp else 86.dp
    val cardHeight = if (settings.landscapePoster) 89.dp else 120.dp
    val breathAlphaState: State<Float>? = if (settings.cardBorderBreathingEnabled) {
        rememberInfiniteTransition(label = "previewBorderBreath").animateFloat(
            initialValue = 1.0f,
            targetValue = 0.58f,
            animationSpec = infiniteRepeatable(
                animation = tween(1200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "previewBorderAlpha",
        )
    } else {
        null
    }
    val glowBrush = remember(accent) {
        Brush.radialGradient(
            colors = listOf(
                accent.copy(alpha = 0.42f),
                CineArkPalette.PreviewStage.AmbientSecondary.copy(alpha = 0.14f),
                Color.Transparent,
            ),
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(142.dp)
                .clip(PreviewStageShape12)
                .background(CineArkBg),
            contentAlignment = Alignment.Center,
        ) {
            if (settings.cardGlowEnabled) {
                Box(
                    modifier = Modifier
                        .size(width = cardWidth + 52.dp, height = cardHeight + 48.dp)
                        .background(glowBrush),
                )
            }
            Box(
                modifier = Modifier
                    .size(width = cardWidth + 5.dp, height = cardHeight + 5.dp)
                    .drawBehind {
                        val strokePx = 2.dp.toPx()
                        val halfStroke = strokePx / 2f
                        val radiusPx = 11.dp.toPx()
                        drawRoundRect(
                            brush = PreviewBorderBrush,
                            topLeft = Offset(halfStroke, halfStroke),
                            size = Size(size.width - strokePx, size.height - strokePx),
                            cornerRadius = CornerRadius(radiusPx, radiusPx),
                            style = Stroke(width = strokePx),
                            alpha = breathAlphaState?.value ?: 1.0f,
                        )
                    }
                    .padding(3.dp)
                    .clip(PreviewInnerShape8)
                    .background(PreviewPosterBrush),
            ) {
                // 底部片名微缩信息（仅副标题避让右下角评分，保证主标题完整显示）
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 7.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "星际穿越",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                    )
                    Text(
                        text = if (settings.landscapePoster) "2014 · 科幻" else "2014",
                        fontSize = 8.sp,
                        color = CineArkTextBody,
                        maxLines = 1,
                        modifier = Modifier.padding(end = if (settings.showCardRatings) 38.dp else 0.dp),
                    )
                }
                if (settings.showCardWatchIndicators) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(5.dp)
                            .clip(PreviewBadgeShape5)
                            .background(PreviewUnwatchedBadgeBrush)
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = "未看 3",
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            color = ArkFocusText,
                        )
                    }
                }
                if (settings.showCardRatings) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(5.dp)
                            .clip(PreviewMiniShape4)
                            .background(CineArkBg.copy(alpha = 0.82f))
                            .border(0.6.dp, CineArkPrimary.copy(alpha = 0.45f), PreviewMiniShape4)
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = "★ 9.4",
                            fontSize = 8.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SettingsDeckPalette.StatusAmber,
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PreviewMiniChip("启动：${settings.startupPage}", Modifier.weight(1f))
            PreviewMiniChip("语言：${formatMetadataLangLabel(settings.preferredMetadataLang)}")
        }
    }
}

@Composable
private fun SubtitleFramePreview(settings: AppSettingsStore.Settings) {
    val subColor = when (settings.subtitleColor) {
        "黄色" -> CineArkPalette.SubtitleSwatches.Yellow
        "浅灰" -> CineArkPalette.SubtitleSwatches.LightGray
        else -> CineArkPalette.SubtitleSwatches.White
    }
    val subSize = when (settings.subtitleSize) {
        "小" -> 11.sp
        "大" -> 15.5.sp
        "特大" -> 18.sp
        else -> 13.sp
    }
    val bottomPad = when (settings.subtitlePosition) {
        "底部" -> 8.dp
        "偏高" -> 34.dp
        else -> 18.dp
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(PreviewFrameShape10)
                .background(PreviewSubtitleBgBrush)
                .border(1.dp, CineArkGlassBorder, PreviewFrameShape10),
        ) {
            // 极简电影黑边暗示
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .align(Alignment.TopCenter)
                    .background(CineArkScrimMedium),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .align(Alignment.BottomCenter)
                    .background(CineArkScrimMedium),
            )
            if (settings.subtitleEnabled) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = bottomPad, start = 8.dp, end = 8.dp)
                        .clip(PreviewMiniShape4)
                        .background(CineArkBg.copy(alpha = 0.45f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "欢迎回到 CineArk 影院",
                        fontSize = subSize,
                        fontWeight = FontWeight.Medium,
                        color = subColor,
                        style = MaterialTheme.typography.bodySmall.copy(
                            shadow = PreviewSubtitleShadow,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(PreviewTagShape7)
                        .background(CineArkBg.copy(alpha = 0.45f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "字幕已关闭",
                        style = MaterialTheme.typography.labelSmall,
                        color = SettingsDeckPalette.TextMuted,
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PreviewMiniChip("解码：${if (settings.ffmpegAudioDecode) "FFmpeg" else "系统"}", Modifier.weight(1f))
            PreviewMiniChip("版本：${formatVideoVersionRuleSummary(settings)}")
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PreviewMiniChip("缓冲：${settings.playbackBufferMode} · ${settings.customBufferDurationSec}s", Modifier.weight(1f))
            PreviewMiniChip("内存：${settings.customBufferMemoryMb}MB${if (settings.readAheadEnabled) " · 预读" else ""}")
        }
        val showRefreshRate = resolveShouldShowDisplayRefreshRate(LocalArkUiProfile.current)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (showRefreshRate) {
                val rateLabel = if (settings.autoMatchFrameRate) "自动匹配" else "系统默认"
                val delayLabel = formatRefreshRateDelayLabel(settings.refreshRateSwitchDelayMs)
                PreviewMiniChip("刷新率：$rateLabel · 延迟 $delayLabel", Modifier.weight(1f))
                PreviewMiniChip(
                    if (settings.nextEpisodePreload) "下集预载：${settings.nextEpisodePreloadTriggerPercent}%" else "下集预载：关",
                )
            } else {
                PreviewMiniChip(
                    if (settings.nextEpisodePreload) "下集预载：${settings.nextEpisodePreloadTriggerPercent}%" else "下集预载：关",
                    Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun PlaybackTimelinePreview(settings: AppSettingsStore.Settings) {
    val stepSec = settings.seekStepMs / 1000L
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(PreviewFrameShape10)
                .background(PreviewTimelineBgBrush)
                .border(1.dp, CineArkGlassBorder, PreviewFrameShape10)
                .padding(10.dp),
        ) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(PreviewInnerShape8)
                        .background(CineArkScrimMedium)
                        .border(1.dp, CineArkGlassBorder, PreviewInnerShape8)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "« ${stepSec}s  |  ${stepSec}s »",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                }
                Text(
                    text = "跳转延迟：${formatSeekDelayLabel(settings.seekDelaySec)}",
                    fontSize = 9.sp,
                    color = SettingsDeckPalette.TextSecondary,
                )
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                if (settings.markIntroOnBar) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "OP",
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            color = CineArkSuccess,
                            modifier = Modifier.padding(start = 18.dp),
                        )
                        Text(
                            text = "ED",
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            color = SettingsDeckPalette.StatusAmber,
                            modifier = Modifier.padding(end = 18.dp),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(PreviewBarShape3)
                        .background(CineArkGlassHighlight),
                ) {
                    // 已播放进度
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.42f)
                            .fillMaxHeight()
                            .background(Color.White.copy(alpha = 0.85f)),
                    )
                    if (settings.markIntroOnBar) {
                        // 片头标记段 OP
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.20f)
                                .fillMaxHeight()
                                .padding(start = 16.dp)
                                .background(CineArkSuccess),
                        )
                        // 片尾标记段 ED
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxWidth(0.18f)
                                .fillMaxHeight()
                                .padding(end = 10.dp)
                                .background(SettingsDeckPalette.StatusAmber),
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PreviewMiniChip("跳过：${settings.introSkipBehavior}", Modifier.weight(1f))
            PreviewMiniChip("头${if (settings.skipIntro) "开" else "关"} / 尾${if (settings.skipOutro) "开" else "关"}")
        }
    }
}

@Composable
private fun DanmakuCanvasPreview(
    settings: AppSettingsStore.Settings,
    accent: Color,
) {
    val areaFraction = when (settings.danmakuArea) {
        "1/4 屏" -> 0.25f
        "半屏" -> 0.50f
        "3/4 屏" -> 0.75f
        else -> 1.0f
    }
    val fontSize = when (settings.danmakuFontSize) {
        "小" -> 8.5.sp
        "大" -> 12.5.sp
        else -> 10.5.sp
    }
    val textAlpha = if (settings.danmakuEnabled) settings.danmakuOpacity.coerceIn(0.2f, 1f) else 0.14f

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(PreviewFrameShape10)
                .background(PreviewDanmakuBgBrush)
                .border(1.dp, CineArkGlassBorder, PreviewFrameShape10),
        ) {
            // 活跃弹幕区域蒙层与底界线
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(areaFraction)
                    .background(accent.copy(alpha = 0.08f))
                    .align(Alignment.TopCenter),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .align(Alignment.BottomCenter)
                        .background(accent.copy(alpha = 0.55f)),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = "这镜头构图太绝了！",
                    fontSize = fontSize,
                    color = Color.White.copy(alpha = textAlpha),
                    maxLines = 1,
                    modifier = Modifier.padding(start = 6.dp),
                )
                Text(
                    text = "高能预警 23333",
                    fontSize = fontSize,
                    color = CineArkPalette.PreviewStage.DanmakuBlue.copy(alpha = textAlpha),
                    maxLines = 1,
                    modifier = Modifier.align(Alignment.End).padding(end = 4.dp),
                )
                if (areaFraction >= 0.45f) {
                    Text(
                        text = "配乐一起鸡皮疙瘩起来了",
                        fontSize = fontSize,
                        color = CineArkPalette.PreviewStage.DanmakuGold.copy(alpha = textAlpha),
                        maxLines = 1,
                        modifier = Modifier.padding(start = 26.dp),
                    )
                }
                if (areaFraction >= 0.72f) {
                    Text(
                        text = "二刷打卡 · 经典神作",
                        fontSize = fontSize,
                        color = CineArkPalette.PreviewStage.DanmakuPink.copy(alpha = textAlpha),
                        maxLines = 1,
                        modifier = Modifier.align(Alignment.End).padding(end = 16.dp),
                    )
                }
            }
            if (!settings.danmakuEnabled) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(PreviewTagShape7)
                        .background(CineArkScrimMedium)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "弹幕已关闭",
                        style = MaterialTheme.typography.labelSmall,
                        color = SettingsDeckPalette.TextSecondary,
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            PreviewMiniChip("${(settings.danmakuOpacity * 100).toInt()}%")
            PreviewMiniChip("速度 ${settings.danmakuSpeed}")
            PreviewMiniChip(settings.danmakuArea, Modifier.weight(1f))
        }
    }
}

@Composable
private fun LibraryTelemetryPreview(
    settings: AppSettingsStore.Settings,
    tmdbStatus: String?,
    accent: Color,
) {
    val hasCustomKey = settings.tmdbApiKey.isNotBlank()
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        PreviewStatusLine(
            dotColor = if (hasCustomKey) SettingsDeckPalette.StatusGreen else SettingsDeckPalette.TextMuted,
            title = "TMDb Key",
            value = if (hasCustomKey) "已配置" else "内置 / 维基",
        )
        if (!tmdbStatus.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(PreviewTagShape7)
                    .background(accent.copy(alpha = 0.12f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    text = tmdbStatus,
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        PreviewStatusLine(
            dotColor = accent,
            title = "搜索范围",
            value = formatSearchSourceSummary(settings.searchSource),
        )
        PreviewStatusLine(
            dotColor = if (settings.crossServerSearch) SettingsDeckPalette.StatusGreen else SettingsDeckPalette.TextMuted,
            title = "跨服搜索",
            value = if (settings.crossServerSearch) "已开启" else "仅当前服",
        )
        PreviewStatusLine(
            dotColor = if (settings.homeRankings) accent else SettingsDeckPalette.TextMuted,
            title = "首页榜单",
            value = if (settings.homeRankings) formatHomeChartLayoutsSummary(settings.homeChartLayouts) else "已关闭",
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            PreviewMiniChip("排序：${settings.libraryDefaultSort}", Modifier.weight(1f))
            PreviewMiniChip("预取：${if (settings.mediaPrefetch) "开" else "关"}")
        }
    }
}

@Composable
private fun DataHealthPreview(
    cacheStatus: String?,
    backupStatus: String?,
    updateStatus: String?,
    localBackupExists: Boolean,
    accent: Color,
) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(PreviewPillShape9)
                .background(CineArkGlassBorder)
                .padding(horizontal = 9.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "CineArk",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = SettingsDeckPalette.TextPrimary,
            )
            Text(
                text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                style = MaterialTheme.typography.labelSmall,
                color = accent,
            )
        }
        PreviewStatusLine(
            dotColor = accent,
            title = "更新状态",
            value = updateStatus ?: "未检查",
        )
        PreviewStatusLine(
            dotColor = if (localBackupExists) SettingsDeckPalette.StatusGreen else SettingsDeckPalette.TextMuted,
            title = "本机备份",
            value = if (localBackupExists) "已有备份" else "无备份",
        )
        if (!backupStatus.isNullOrBlank()) {
            PreviewMiniChip(backupStatus, Modifier.fillMaxWidth())
        }
        PreviewStatusLine(
            dotColor = SettingsDeckPalette.TextSecondary,
            title = "媒体缓存",
            value = cacheStatus ?: "正常",
        )
    }
}

@Composable
private fun PreviewStatusLine(
    dotColor: Color,
    title: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = SettingsDeckPalette.TextSecondary,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = SettingsDeckPalette.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PreviewMiniChip(
    text: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(PreviewTagShape7)
            .background(CineArkGlassBorder)
            .padding(horizontal = 7.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 9.5.sp,
            color = SettingsDeckPalette.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
