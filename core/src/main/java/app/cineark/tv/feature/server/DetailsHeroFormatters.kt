package app.cineark.tv.feature.server

import androidx.compose.runtime.Immutable
import app.cineark.tv.core.model.normalizeDvProfile
import app.cineark.tv.feature.metadata.AggregatedMetadata
import java.util.Locale

/**
 * 详情页 Hero 活规格栏的多片源结构化展示模型。
 *
 * 规则：保留「分辨率 · 动态范围 · 码率」完整文案；缺失码率时省略第三段，不回填体积或文件名。
 */
@Immutable
data class HeroLiveVersionSpec(
    val resolution: String?,
    val videoRange: String?,
    val dvProfile: String?,
    val bitrateText: String?,
    val fallbackName: String,
) {
    val hasStructuredSpec: Boolean
        get() = resolution != null || dvProfile != null || videoRange != null || bitrateText != null
}

/**
 * 详情页 Hero 右下角主创单行模型。
 */
@Immutable
data class HeroCreditLine(
    val label: String,
    val value: String,
)

private val HERO_CREW_ROLES = setOf(
    "director",
    "writer",
    "producer",
    "composer",
    "gueststar",
    "导演",
    "编剧",
    "制片人",
    "监制",
)

private fun formatHeroBitrateShort(bps: Long): String =
    if (bps >= 1_000_000L) String.format(Locale.ROOT, "%.1f Mbps", bps / 1_000_000.0)
    else "${(bps / 1_000L).coerceAtLeast(1L)} kbps"

/**
 * 构建详情页 Hero 活规格栏的多片源结构化展示模型。
 */
fun buildHeroLiveVersionSpec(
    version: MediaVersion,
    titleHints: List<String> = emptyList(),
    itemYear: Int? = null,
): HeroLiveVersionSpec {
    val resolution = version.resolution?.trim()?.takeIf { it.isNotEmpty() }
    val dvProfile = normalizeDvProfile(version.dvProfile)
    val videoRange = version.videoRange?.trim()?.takeIf { it.isNotEmpty() }
    val bitrateText = version.bitrate?.takeIf { it > 0L }?.let(::formatHeroBitrateShort)
    val fallbackName = stripVersionTitlePrefix(version.name, titleHints, itemYear)
        .ifBlank { version.name.trim().ifBlank { "默认片源" } }
    return HeroLiveVersionSpec(
        resolution = resolution,
        videoRange = videoRange,
        dvProfile = dvProfile,
        bitrateText = bitrateText,
        fallbackName = fallbackName,
    )
}

/**
 * 计算字符串在等宽视觉预算下的近似宽度单位（CJK/全角计 2，ASCII/半角计 1）。
 */
internal fun measureHeroCreditVisualUnits(text: String): Int {
    var units = 0
    for (ch in text) {
        units += if (ch.code > 0x00FF) 2 else 1
    }
    return units
}

/**
 * 按完整词条拼接文本，超出视觉预算即停止，绝不在半个词中间截断加省略号。
 */
internal fun fitCompleteHeroCreditItems(
    items: List<String>,
    separator: String,
    maxUnits: Int,
    maxCount: Int,
): String? {
    val cleaned = items.asSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinctBy { it.lowercase(Locale.ROOT) }
        .take(maxCount)
        .toList()
    if (cleaned.isEmpty()) return null

    val sepUnits = measureHeroCreditVisualUnits(separator)
    val accepted = mutableListOf<String>()
    var usedUnits = 0
    for (entry in cleaned) {
        val entryUnits = measureHeroCreditVisualUnits(entry)
        val delta = if (accepted.isEmpty()) entryUnits else sepUnits + entryUnits
        if (usedUnits + delta <= maxUnits) {
            accepted += entry
            usedUnits += delta
        } else {
            break
        }
    }
    if (accepted.isEmpty()) {
        val first = cleaned.first()
        if (measureHeroCreditVisualUnits(first) <= maxUnits + 12) {
            return first
        }
        return null
    }
    return accepted.joinToString(separator)
}

/**
 * 构建详情页 Hero 右下角主创行（双端横屏/TV 通用）：
 * - 电影：优先提取 `导演` + 首个出品方（`制作`）；无导演时仅保留单行 `制作`，避免与下方「演职员」行重复。
 * - 剧集：保留 `制作`（最多 2 个完整出品方）+ `主演`（最多 3 个完整演员名）。
 * - 全部采用完整词条截断，不输出半截省略号。
 */
fun buildHeroCreditsLines(
    item: LibraryItem?,
    md: AggregatedMetadata?,
    maxUnitsPerLine: Int = 34,
): List<HeroCreditLine> {
    if (item == null && md == null) return emptyList()
    val isSeriesLike = item?.type == ItemType.SERIES ||
        item?.type == ItemType.SEASON ||
        item?.type == ItemType.EPISODE

    if (!isSeriesLike) {
        val directors = item?.castMembers.orEmpty()
            .filter { member ->
                val role = member.character?.trim().orEmpty()
                role.equals("Director", ignoreCase = true) || role == "导演"
            }
            .map { it.name }
        val directorLine = fitCompleteHeroCreditItems(
            items = directors,
            separator = "、",
            maxUnits = maxUnitsPerLine,
            maxCount = 2,
        )
        val studioLine = fitCompleteHeroCreditItems(
            items = item?.studios.orEmpty().take(1),
            separator = " / ",
            maxUnits = maxUnitsPerLine,
            maxCount = 1,
        )
        return buildList {
            if (directorLine != null) add(HeroCreditLine("导演", directorLine))
            if (studioLine != null) add(HeroCreditLine("制作", studioLine))
        }
    }

    val studioLine = fitCompleteHeroCreditItems(
        items = item?.studios.orEmpty(),
        separator = " / ",
        maxUnits = maxUnitsPerLine,
        maxCount = 2,
    )
    val actorCandidates = item?.castMembers.orEmpty()
        .filter { member ->
            val role = member.character?.trim()?.lowercase(Locale.ROOT).orEmpty()
            role !in HERO_CREW_ROLES
        }
        .map { it.name }
        .ifEmpty { md?.cast.orEmpty().map { it.name } }
        .ifEmpty { item?.people.orEmpty() }
    val castLine = fitCompleteHeroCreditItems(
        items = actorCandidates,
        separator = "、",
        maxUnits = maxUnitsPerLine,
        maxCount = 3,
    )
    return buildList {
        if (studioLine != null) add(HeroCreditLine("制作", studioLine))
        if (castLine != null) add(HeroCreditLine("主演", castLine))
    }
}
