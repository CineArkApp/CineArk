package app.cineark.tv.feature.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveShouldShowTvHints
import app.cineark.tv.core.ui.theme.CardFocusRing
import app.cineark.tv.core.ui.theme.CineArkAccent
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPalette
import app.cineark.tv.core.ui.theme.CineArkPrimary

internal val PreviewCardShape16 = RoundedCornerShape(16.dp)
internal val PreviewStageShape12 = RoundedCornerShape(12.dp)
internal val PreviewFrameShape10 = RoundedCornerShape(10.dp)
internal val PreviewPillShape9 = RoundedCornerShape(9.dp)
internal val PreviewInnerShape8 = RoundedCornerShape(8.dp)
internal val PreviewTagShape7 = RoundedCornerShape(7.dp)
internal val PreviewChipShape6 = RoundedCornerShape(6.dp)
internal val PreviewBadgeShape5 = RoundedCornerShape(5.dp)
internal val PreviewMiniShape4 = RoundedCornerShape(4.dp)
internal val PreviewBarShape3 = RoundedCornerShape(3.dp)

internal val PreviewBorderBrush = Brush.linearGradient(
    colors = listOf(CineArkGoldLight, CardFocusRing, CineArkAccent),
)
internal val PreviewPosterBrush = Brush.linearGradient(
    colors = listOf(
        CineArkPalette.PreviewStage.PosterTop,
        CineArkPalette.PreviewStage.PosterMid,
        CineArkPalette.PreviewStage.PosterBottom,
    ),
)
internal val PreviewUnwatchedBadgeBrush = Brush.horizontalGradient(
    colors = listOf(CineArkGoldLight, CineArkPrimary),
)
internal val PreviewSubtitleBgBrush = Brush.verticalGradient(
    colors = listOf(
        CineArkPalette.PreviewStage.BackdropTop,
        CineArkPalette.PreviewStage.BackdropMid,
        CineArkPalette.PreviewStage.BackdropBottom,
    ),
)
internal val PreviewTimelineBgBrush = Brush.verticalGradient(
    colors = listOf(
        CineArkPalette.PreviewStage.TimelineTop,
        CineArkPalette.PreviewStage.TimelineMid,
        CineArkBg,
    ),
)
internal val PreviewDanmakuBgBrush = Brush.verticalGradient(
    colors = listOf(
        CineArkPalette.PreviewStage.DanmakuTop,
        CineArkPalette.PreviewStage.DanmakuMid,
        CineArkBg,
    ),
)
internal val PreviewSubtitleShadow = Shadow(
    color = Color.Black,
    offset = Offset(0f, 1.5f),
    blurRadius = 3f,
)

/** 右侧实时视觉预览 + 聚焦设置项说明舞台（纯展示，不可聚焦）。 */
@Composable
internal fun SettingsRightStage(
    category: SettingsCategory,
    settings: AppSettingsStore.Settings,
    tvSettings: TvSettings,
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
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 顶部：分类专属实时视觉预览卡（严控高度，避免在 540dp TV 视口下挤占底部说明区）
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
                .padding(horizontal = 11.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                SettingsCategory.DisplayVisual -> PosterCardPreview(settings, tvSettings, category.accent)
                SettingsCategory.PlaybackDecode -> SubtitleFramePreview(settings, tvSettings)
                SettingsCategory.ControlsSkip -> PlaybackTimelinePreview(settings, tvSettings)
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

        // 底部：当前聚焦设置项动态说明卡（保障说明主体与当前值/按键提示绝不重叠裁断）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(PreviewCardShape16)
                .background(SettingsDeckPalette.CardBg)
                .border(1.dp, SettingsDeckPalette.CardBorder, PreviewCardShape16)
                .padding(horizontal = 13.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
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
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = SettingsDeckPalette.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = inspector.description,
                    style = MaterialTheme.typography.bodySmall.copy(lineBreak = LineBreak.Heading),
                    color = SettingsDeckPalette.TextSecondary,
                    lineHeight = 17.sp,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                if (resolveShouldShowTvHints(LocalArkUiProfile.current)) {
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
}

internal fun previewStageTitle(category: SettingsCategory): String = when (category) {
    SettingsCategory.DisplayVisual -> "海报预览"
    SettingsCategory.PlaybackDecode -> "字幕预览"
    SettingsCategory.ControlsSkip -> "进度条预览"
    SettingsCategory.Danmaku -> "弹幕预览"
    SettingsCategory.LibraryServices -> "服务状态"
    SettingsCategory.DataAbout -> "本机状态"
}


@Composable
internal fun PreviewStatusLine(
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
internal fun PreviewMiniChip(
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
            fontSize = 11.5.sp,
            color = SettingsDeckPalette.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
