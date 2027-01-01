package app.cineark.tv.feature.details

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassHighlightStrong
import app.cineark.tv.core.ui.theme.CineArkPalette
import app.cineark.tv.feature.metadata.Ratings
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.core.model.normalizeDvProfile
import java.util.Locale

private val DetailsBadgeShape6 = RoundedCornerShape(6.dp)
private val DetailsBadgeShape4 = RoundedCornerShape(4.dp)

internal sealed interface DetailsSpecBadgeItem {
    val displayText: String

    data class Plain(val text: String) : DetailsSpecBadgeItem {
        override val displayText: String get() = text
    }

    data class DolbyVision(val profile: String) : DetailsSpecBadgeItem {
        override val displayText: String get() = "DV P$profile"
    }
}

internal data class DetailsSplitSpecBadges(
    val videoBadges: List<DetailsSpecBadgeItem>,
    val audioBadge: String?,
)

/**
 * 将规格徽章拆分为「视频规格项 + 音频摘要」，供活规格栏按片源/音轨是否可切换分别渲染，避免重复显示。
 */
internal fun buildDetailsSplitSpecBadges(
    activeVersion: MediaVersion?,
    activeAudio: MediaAudioTrack?,
    mediaOwner: LibraryItem?,
    item: LibraryItem?,
    hasMultiVersion: Boolean = false,
): DetailsSplitSpecBadges {
    val resolution = (
        if (activeVersion != null && hasMultiVersion) activeVersion.resolution
        else activeVersion?.resolution ?: mediaOwner?.resolution ?: item?.resolution
        )?.trim()?.takeIf { it.isNotEmpty() }
    val videoRange = (
        if (activeVersion != null && hasMultiVersion) activeVersion.videoRange
        else activeVersion?.videoRange ?: mediaOwner?.videoRange ?: item?.videoRange
        )?.trim()?.takeIf { it.isNotEmpty() }
    val dvProfile = normalizeDvProfile(
        if (activeVersion != null && hasMultiVersion) activeVersion.dvProfile
        else activeVersion?.dvProfile ?: mediaOwner?.dvProfile ?: item?.dvProfile,
    )
    val activeAudioSpec = activeAudio?.let { track ->
        val ch = track.channelLayout?.trim()?.takeIf { it.isNotEmpty() }
            ?: track.channels?.let { c ->
                when (c) {
                    1 -> "1.0"
                    2 -> "2.0"
                    6 -> "5.1"
                    8 -> "7.1"
                    else -> "${c}ch"
                }
            }
        listOfNotNull(track.codec?.trim()?.takeIf { it.isNotEmpty() }, ch)
            .joinToString(" ")
            .takeIf { it.isNotBlank() }
    }
    val audioSummary = (
        activeAudioSpec
            ?: if (activeVersion != null && hasMultiVersion) activeVersion.audioSummary
            else activeVersion?.audioSummary ?: mediaOwner?.audioSummary ?: item?.audioSummary
        )?.replace("|", "")
        ?.replace(Regex("\\s+"), " ")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

    val videoBadges = buildList {
        resolution?.let { add(DetailsSpecBadgeItem.Plain(it)) }
        if (dvProfile != null) {
            add(DetailsSpecBadgeItem.DolbyVision(dvProfile))
        } else {
            videoRange?.let { add(DetailsSpecBadgeItem.Plain(it)) }
        }
    }
    return DetailsSplitSpecBadges(videoBadges = videoBadges, audioBadge = audioSummary)
}

/**
 * 构建详情页上方规格徽章结构列表（杜比视界含 Profile 时使用方案 A 双段微标项）。
 */
internal fun buildDetailsSpecBadgeItems(
    activeVersion: MediaVersion?,
    activeAudio: MediaAudioTrack?,
    mediaOwner: LibraryItem?,
    item: LibraryItem?,
    hasMultiVersion: Boolean = false,
): List<DetailsSpecBadgeItem> {
    val split = buildDetailsSplitSpecBadges(
        activeVersion = activeVersion,
        activeAudio = activeAudio,
        mediaOwner = mediaOwner,
        item = item,
        hasMultiVersion = hasMultiVersion,
    )
    return buildList {
        addAll(split.videoBadges)
        split.audioBadge?.let { add(DetailsSpecBadgeItem.Plain(it)) }
    }
}

/**
 * 构建详情页上方规格徽章列表（始终完整展示分辨率 / 动态范围 / 音频，并随当前选中版本与音轨同步更新）。
 */
internal fun buildDetailsSpecBadges(
    activeVersion: MediaVersion?,
    activeAudio: MediaAudioTrack?,
    mediaOwner: LibraryItem?,
    item: LibraryItem?,
    hasMultiVersion: Boolean = false,
): List<String> = buildDetailsSpecBadgeItems(
    activeVersion = activeVersion,
    activeAudio = activeAudio,
    mediaOwner = mediaOwner,
    item = item,
    hasMultiVersion = hasMultiVersion,
).map { it.displayText }

internal data class RatingBadgeModel(
    val source: String,
    val scoreText: String,
    val accentColor: Color,
    val contentColor: Color,
)

/**
 * 构建带明确来源标注的评分徽章列表（豆瓣 / IMDb / TMDB / 烂番茄 / Bangumi / 影评 / 媒体库）。
 * 规则：永不输出无来源裸分，也绝不将 Emby/Jellyfin CommunityRating 伪装成 TMDB；
 *       当 [enabledSources] 非 null 时严格按用户勾选集合输出（空集 = 全部隐藏）。
 */
internal fun buildRatingBadges(
    ratings: Ratings?,
    serverCommunityRating: Double?,
    serverCriticRating: Int? = null,
    maxCount: Int = 6,
    enabledSources: Set<String>? = null,
): List<RatingBadgeModel> {
    if (maxCount <= 0) return emptyList()
    if (enabledSources != null && enabledSources.isEmpty()) return emptyList()
    fun allowed(source: String): Boolean = enabledSources == null || source in enabledSources

    val list = mutableListOf<RatingBadgeModel>()
    if (allowed("豆瓣")) {
        ratings?.douban?.takeIf { it > 0.0 }?.let { score ->
            list += RatingBadgeModel(
                source = "豆瓣",
                scoreText = String.format(Locale.ROOT, "%.1f", score),
                accentColor = CineArkPalette.Ratings.DoubanBg,
                contentColor = Color.White,
            )
        }
    }
    if (allowed("IMDb")) {
        ratings?.imdb?.takeIf { it > 0.0 }?.let { score ->
            list += RatingBadgeModel(
                source = "IMDb",
                scoreText = String.format(Locale.ROOT, "%.1f", score),
                accentColor = CineArkPalette.Ratings.ImdbBg,
                contentColor = CineArkPalette.Ratings.ImdbFg,
            )
        }
    }
    if (allowed("TMDB")) {
        ratings?.tmdb?.takeIf { it > 0.0 }?.let { score ->
            list += RatingBadgeModel(
                source = "TMDB",
                scoreText = String.format(Locale.ROOT, "%.1f", score),
                accentColor = CineArkPalette.Ratings.TmdbBg,
                contentColor = Color.White,
            )
        }
    }
    if (allowed("烂番茄")) {
        ratings?.RT?.takeIf { it in 1..100 }?.let { score ->
            list += RatingBadgeModel(
                source = "烂番茄",
                scoreText = "${score}%",
                accentColor = CineArkPalette.Ratings.RottenTomatoesBg,
                contentColor = Color.White,
            )
        }
    }
    if (allowed("Bangumi")) {
        ratings?.bangumi?.takeIf { it > 0.0 }?.let { score ->
            list += RatingBadgeModel(
                source = "Bangumi",
                scoreText = String.format(Locale.ROOT, "%.1f", score),
                accentColor = CineArkPalette.Ratings.BangumiBg,
                contentColor = CineArkPalette.Ratings.BangumiFg,
            )
        }
    }
    if (allowed("媒体库") && (ratings?.RT == null || !allowed("烂番茄"))) {
        serverCriticRating?.takeIf { it in 1..100 }?.let { score ->
            list += RatingBadgeModel(
                source = "影评",
                scoreText = "${score}%",
                accentColor = CineArkPalette.Ratings.CriticBg,
                contentColor = Color.White,
            )
        }
    }
    val serverScore = serverCommunityRating?.takeIf { it > 0.0 }
    val showServerScore = if (enabledSources != null) {
        "媒体库" in enabledSources
    } else {
        val hasTmdb = ratings?.tmdb?.let { it > 0.0 } == true
        !hasTmdb && (list.isEmpty() || list.size < maxCount)
    }
    if (serverScore != null && showServerScore) {
        list += RatingBadgeModel(
            source = "媒体库",
            scoreText = String.format(Locale.ROOT, "%.1f", serverScore),
            accentColor = CineArkPalette.Ratings.ServerBg,
            contentColor = ArkTextPrimary,
        )
    }
    return list.take(maxCount)
}

internal fun resolveDetailsResumeTarget(
    item: LibraryItem?,
    currentWatchingEpisode: LibraryItem?,
    detailsPreviewEpisode: LibraryItem?,
): LibraryItem? = when {
    item == null -> null
    item.type == ItemType.SERIES || item.type == ItemType.EPISODE ->
        currentWatchingEpisode ?: detailsPreviewEpisode ?: item.takeIf { it.type == ItemType.EPISODE }
    else -> item
}

internal fun hasDetailsResumeProgress(
    item: LibraryItem?,
    currentWatchingEpisode: LibraryItem?,
    detailsPreviewEpisode: LibraryItem?,
): Boolean {
    val resumeTarget = resolveDetailsResumeTarget(item, currentWatchingEpisode, detailsPreviewEpisode)
    return resumeTarget != null &&
        !resumeTarget.userDataPlayed &&
        (resumeTarget.playbackPositionTicks ?: 0L) > 0L
}

private fun formatDetailsResumeTimestamp(ticks: Long): String {
    val totalSec = (ticks / 10_000_000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}

internal fun resolveDetailsPlayButtonLabel(
    item: LibraryItem?,
    currentWatchingEpisode: LibraryItem?,
    detailsPreviewEpisode: LibraryItem?,
    explicitlySelectedEpisode: Boolean = false,
): String {
    if (item == null) return "暂无片源"
    val resumeTarget = resolveDetailsResumeTarget(item, currentWatchingEpisode, detailsPreviewEpisode)
    val epCode = if (resumeTarget != null && (resumeTarget.type == ItemType.EPISODE || item.type == ItemType.SERIES)) {
        buildString {
            resumeTarget.parentIndexNumber?.takeIf { it > 0 }?.let { append("S$it:") }
            resumeTarget.indexNumber?.takeIf { it > 0 }?.let { append("E$it") }
        }
    } else ""
    val ticks = resumeTarget?.playbackPositionTicks ?: 0L
    if (resumeTarget == null || resumeTarget.userDataPlayed || ticks <= 0L) {
        if (explicitlySelectedEpisode && resumeTarget != null) {
            val label = epCode.ifBlank { resumeTarget.indexNumber?.let { "第 $it 集" } ?: resumeTarget.name }
            return "播放 $label"
        }
        return "立即观看"
    }
    val timeText = formatDetailsResumeTimestamp(ticks)
    return if (epCode.isNotEmpty()) {
        "继续播放 $epCode · $timeText"
    } else {
        "继续播放 · $timeText"
    }
}

/** 详情页毛玻璃多源评分徽章：左侧品牌色来源小标签 + 右侧加粗分值。 */
@Composable
internal fun DetailsSourceRatingBadge(badge: RatingBadgeModel) {
    Row(
        modifier = Modifier
            .height(26.dp)
            .clip(DetailsBadgeShape6)
            .background(CineArkBg.copy(alpha = 0.72f))
            .border(0.8.dp, CineArkGlassBorder, DetailsBadgeShape6)
            .padding(start = 3.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .clip(DetailsBadgeShape4)
                .background(badge.accentColor)
                .padding(horizontal = 5.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = badge.source,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 12.sp),
                fontWeight = FontWeight.ExtraBold,
                color = badge.contentColor,
                maxLines = 1,
            )
        }
        Text(
            text = badge.scoreText,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp, lineHeight = 14.sp),
            fontWeight = FontWeight.Bold,
            color = ArkTextPrimary,
            maxLines = 1,
        )
    }
}

/** 统一极简细描边毛玻璃规格胶囊（默认 26dp，活规格栏传 28dp 与交互芯片齐平）。 */
@Composable
internal fun DetailsGlassBadge(
    text: String,
    height: androidx.compose.ui.unit.Dp = 26.dp,
) {
    Box(
        Modifier
            .height(height)
            .clip(DetailsBadgeShape6)
            .background(CineArkGlassHighlightStrong)
            .border(0.8.dp, CineArkGlassBorderStrong, DetailsBadgeShape6)
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = ArkTextPrimary,
        )
    }
}
