package app.cineark.tv.feature.settings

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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveShouldShowDisplayRefreshRate
import app.cineark.tv.core.ui.adaptive.resolveShouldShowDpadSeekSettings
import app.cineark.tv.core.ui.adaptive.resolveShouldShowIecPassthrough
import app.cineark.tv.core.ui.adaptive.resolveShouldShowTvFocusSettings
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkPalette
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkScrimMedium
import app.cineark.tv.core.ui.theme.CineArkSuccess
import app.cineark.tv.core.ui.theme.CineArkTextBody

@Composable
internal fun PosterCardPreview(
    settings: AppSettingsStore.Settings,
    accent: Color,
) {
    val showTvFocus = resolveShouldShowTvFocusSettings(LocalArkUiProfile.current)
    val cardWidth = if (settings.landscapePoster) 158.dp else 86.dp
    val cardHeight = if (settings.landscapePoster) 89.dp else 120.dp
    val breathAlphaState: State<Float>? = if (showTvFocus && settings.cardBorderBreathingEnabled) {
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
            if (showTvFocus && settings.cardGlowEnabled) {
                Box(
                    modifier = Modifier
                        .size(width = cardWidth + 52.dp, height = cardHeight + 48.dp)
                        .background(glowBrush),
                )
            }
            Box(
                modifier = Modifier
                    .then(
                        if (showTvFocus) {
                            Modifier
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
                        } else {
                            Modifier
                                .size(width = cardWidth, height = cardHeight)
                                .border(1.dp, CineArkGlassBorder, PreviewInnerShape8)
                        },
                    )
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
internal fun SubtitleFramePreview(settings: AppSettingsStore.Settings) {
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
        val profile = LocalArkUiProfile.current
        val showIec = resolveShouldShowIecPassthrough(profile)
        val effectiveAudio = AudioOutputMode.effectiveForPlatform(settings.audioOutputModeEnum, isTv = showIec)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PreviewMiniChip("音频：${effectiveAudio.shortLabelFor(isTv = showIec)}", Modifier.weight(1f))
            PreviewMiniChip("版本：${formatVideoVersionRuleSummary(settings, isTv = profile.isTv)}")
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PreviewMiniChip("杜比 P7：${settings.dvCompatModeEnum.shortLabel}", Modifier.weight(1f))
            PreviewMiniChip("缓冲：${settings.playbackBufferMode} · ${settings.customBufferDurationSec}s")
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PreviewMiniChip("内存：${settings.customBufferMemoryMb}MB${if (settings.readAheadEnabled) " · 预读" else ""}", Modifier.weight(1f))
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
internal fun PlaybackTimelinePreview(settings: AppSettingsStore.Settings) {
    val showDpadSeek = resolveShouldShowDpadSeekSettings(LocalArkUiProfile.current)
    val stepSec = settings.seekStepMs / 1000L
    val seekPillLabel = if (showDpadSeek) "« ${stepSec}s  |  ${stepSec}s »" else "« 10s  |  10s »"
    val seekHintLabel = if (showDpadSeek) "跳转延迟：${formatSeekDelayLabel(settings.seekDelaySec)}" else "双击快退/快进 · 拖动即跳"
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
                        text = seekPillLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                }
                Text(
                    text = seekHintLabel,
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
internal fun DanmakuCanvasPreview(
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
internal fun LibraryTelemetryPreview(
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
internal fun DataHealthPreview(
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

