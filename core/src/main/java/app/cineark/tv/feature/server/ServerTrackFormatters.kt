package app.cineark.tv.feature.server

import androidx.compose.runtime.Immutable
import app.cineark.tv.core.model.DvProfileRisk
import app.cineark.tv.core.model.classifyDvProfileRisk
import app.cineark.tv.core.model.formatDetailedDynamicRangeLabel
import app.cineark.tv.core.model.formatDynamicRangeLabel
import app.cineark.tv.core.model.normalizeDvProfile

/** 将常见 ISO 语言码转为可读中文名称；未知码保留大写原文，und/空串返回 null。 */
internal fun formatTrackLanguageName(rawLang: String?): String? {
    val norm = rawLang?.trim()?.lowercase()?.replace('_', '-').orEmpty()
    if (norm.isBlank() || norm == "und" || norm == "unknown") return null
    return when {
        norm in setOf("zh-cn", "zh-hans", "cmn-hans", "chs", "sc") || norm.startsWith("zh-hans-") -> "简体中文"
        norm in setOf("zh-tw", "zh-hk", "zh-mo", "zh-hant", "cmn-hant", "cht", "tc") || norm.startsWith("zh-hant-") -> "繁体中文"
        norm in setOf("zh", "chi", "zho", "cmn") -> "中文"
        norm in setOf("en", "eng") || norm.startsWith("en-") -> "英语"
        norm in setOf("ja", "jpn") || norm.startsWith("ja-") -> "日语"
        norm in setOf("ko", "kor") || norm.startsWith("ko-") -> "韩语"
        norm in setOf("fr", "fra", "fre") || norm.startsWith("fr-") -> "法语"
        norm in setOf("de", "deu", "ger") || norm.startsWith("de-") -> "德语"
        norm in setOf("es", "spa") || norm.startsWith("es-") -> "西班牙语"
        norm in setOf("pt", "por") || norm.startsWith("pt-") -> "葡萄牙语"
        norm in setOf("ru", "rus") || norm.startsWith("ru-") -> "俄语"
        norm in setOf("it", "ita") || norm.startsWith("it-") -> "意大利语"
        norm in setOf("ar", "ara") || norm.startsWith("ar-") -> "阿拉伯语"
        norm in setOf("th", "tha") || norm.startsWith("th-") -> "泰语"
        norm in setOf("vi", "vie") || norm.startsWith("vi-") -> "越南语"
        norm in setOf("id", "ind") || norm.startsWith("id-") -> "印尼语"
        norm in setOf("ms", "msa", "may") || norm.startsWith("ms-") -> "马来语"
        norm in setOf("hi", "hin") || norm.startsWith("hi-") -> "印地语"
        norm in setOf("nl", "nld", "dut") || norm.startsWith("nl-") -> "荷兰语"
        norm in setOf("pl", "pol") || norm.startsWith("pl-") -> "波兰语"
        norm in setOf("tr", "tur") || norm.startsWith("tr-") -> "土耳其语"
        else -> rawLang!!.trim().uppercase()
    }
}

/** 详情页「选择视频版本」行展示模型。 */
data class FormattedVersionRow(
    val leadingText: String?,
    val videoRange: String?,
    val dvProfile: String?,
    val trailingText: String?,
    val primaryText: String,
    val secondaryText: String,
)

/** 格式化详情页片源胶囊文案：「分辨率 · 动态范围 · 码率」（缺失项自动省略）。 */
fun formatVersionCapsuleLabel(
    version: MediaVersion,
    titleHints: List<String> = emptyList(),
    itemYear: Int? = null,
): String {
    val bitrateText = version.bitrate?.takeIf { it > 0L }?.let(::formatBitrateShort)
    val parts = listOfNotNull(
        version.resolution?.trim()?.takeIf { it.isNotEmpty() },
        formatDynamicRangeLabel(version.videoRange, version.dvProfile),
        bitrateText,
    )
    return if (parts.isNotEmpty()) {
        parts.joinToString(" · ")
    } else {
        stripVersionTitlePrefix(version.name, titleHints, itemYear).ifBlank { "默认片源" }
    }
}

/**
 * 为媒体信息页顶栏的多片源切换器批量生成简短且互不重名的标签：
 * - 基线优先展示「分辨率 + 来源标签/动态范围」；
 * - 若多片源间仍存在重名，只对重名组按「动态范围 → 来源词 → 码率 → 文件体积 → 视频编码 → 容器 → 去前缀片源名」逐级追加差异字段；
 * - 若所有规格完全一致，末尾附加 `#1 / #2` 兜底，确保绝不出现两个一模一样的按钮。
 */
fun formatDistinctMediaInfoVersionLabels(
    versions: List<MediaVersion>,
    titleHints: List<String> = emptyList(),
    itemYear: Int? = null,
): List<String> {
    if (versions.isEmpty()) return emptyList()

    data class VersionTraits(
        val res: String?,
        val sourceTag: String?,
        val range: String?,
        val bitrate: String?,
        val size: String?,
        val codec: String?,
        val container: String?,
        val cleanName: String?,
    )

    val traits = versions.map { ver ->
        val res = ver.resolution?.trim()?.takeIf { it.isNotEmpty() }
        val sourceTag = when {
            ver.name.contains("remux", ignoreCase = true) -> "REMUX"
            ver.name.contains("web-dl", ignoreCase = true) || ver.name.contains("webdl", ignoreCase = true) -> "WEB-DL"
            ver.name.contains("bluray", ignoreCase = true) || ver.name.contains("blu-ray", ignoreCase = true) -> "BluRay"
            else -> null
        }
        val range = formatDynamicRangeLabel(ver.videoRange, ver.dvProfile)
        val bitrate = ver.bitrate?.takeIf { it > 0L }?.let(::formatBitrateShort)
        val size = ver.sizeBytes?.takeIf { it > 0L }?.let(::formatFileSizeShort)
        val codec = ver.videoCodec?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val container = ver.container?.trim()?.uppercase()?.takeIf { it.isNotEmpty() && it != "STRM" }
        val cleanName = stripVersionTitlePrefix(ver.name, titleHints, itemYear)
            .trim()
            .takeIf { it.isNotEmpty() && !it.equals(res, ignoreCase = true) }
            ?.let { if (it.length > 16) it.take(15) + "…" else it }
        VersionTraits(res, sourceTag, range, bitrate, size, codec, container, cleanName)
    }

    val labels = versions.indices.map { idx ->
        val t = traits[idx]
        listOfNotNull(t.res, t.sourceTag ?: t.range).joinToString(" ").ifBlank {
            formatVersionCapsuleLabel(versions[idx], titleHints, itemYear)
        }
    }.toMutableList()

    if (versions.size == 1) return labels

    val extractors: List<(VersionTraits) -> String?> = listOf(
        { it.range },
        { it.sourceTag },
        { it.bitrate },
        { it.size },
        { it.codec },
        { it.container },
        { it.cleanName },
    )

    fun appendIfMissing(base: String, extra: String): String =
        if (extra.lowercase() in base.lowercase()) base else "$base · $extra"

    for (extract in extractors) {
        val groups = labels.indices.groupBy { labels[it] }.values.filter { it.size > 1 }
        if (groups.isEmpty()) break
        for (group in groups) {
            val values = group.map { extract(traits[it]) }
            val distinctNonNull = values.filterNotNull().distinct()
            val hasDifference = distinctNonNull.size > 1 || (distinctNonNull.size == 1 && values.any { it == null })
            if (!hasDifference) continue
            for (idx in group) {
                val value = extract(traits[idx]) ?: continue
                labels[idx] = appendIfMissing(labels[idx], value)
            }
        }
    }

    // 最终兜底：若仍存在完全相同的双胞胎片源，追加序号确保唯一
    val remainingDupGroups = labels.indices.groupBy { labels[it] }.values.filter { it.size > 1 }
    for (group in remainingDupGroups) {
        group.forEachIndexed { pos, idx ->
            labels[idx] = "${labels[idx]} #${pos + 1}"
        }
    }

    return labels
}

/**
 * 格式化「选择片源」列表行：
 * - 第一行优先展示「分辨率 · 动态范围 · 音频摘要」；仅当三项全缺失时才回退为去片名前缀的片源名。
 * - 第二行展示「编码 / 码率 / 体积 / 外挂字幕 / 去前缀片源名」，避免与第一行重复显示全名。
 */
fun formatDetailsVersionRow(
    version: MediaVersion,
    titleHints: List<String> = emptyList(),
    itemYear: Int? = null,
): FormattedVersionRow {
    val cleanName = stripVersionTitlePrefix(version.name, titleHints, itemYear)
        .ifBlank { version.name.trim().ifBlank { "默认片源" } }
    val res = version.resolution?.trim()?.takeIf { it.isNotEmpty() }
    val rangeLabel = formatDynamicRangeLabel(version.videoRange, version.dvProfile)
    val audio = version.audioSummary?.trim()?.takeIf { it.isNotEmpty() }
    val hasPrimarySpec = res != null || rangeLabel != null || audio != null

    val leadingText = if (hasPrimarySpec) res else cleanName
    val primaryText = if (hasPrimarySpec) {
        listOfNotNull(res, rangeLabel, audio).joinToString(" · ")
    } else {
        cleanName
    }

    val mbps = version.bitrate?.takeIf { it > 0L }?.let(::formatBitrateShort)
    val sizeLabel = version.sizeBytes?.takeIf { it > 0L }?.let(::formatFileSizeShort)
    val codec = version.videoCodec?.trim()?.takeIf { it.isNotEmpty() }
    val subCount = version.externalSubtitles.size.takeIf { it > 0 }?.let { "外挂字幕 $it 条" }
    val containerLabel = if (codec == null && mbps == null && sizeLabel == null) {
        version.container?.trim()?.takeIf { it.isNotEmpty() && !it.equals("strm", ignoreCase = true) }?.uppercase()
    } else null
    val secondaryName = cleanName.takeIf {
        hasPrimarySpec &&
            it.isNotBlank() &&
            !it.equals(res, ignoreCase = true) &&
            !it.equals(primaryText, ignoreCase = true)
    }

    val secondaryText = listOfNotNull(
        codec,
        mbps,
        sizeLabel,
        containerLabel,
        subCount,
        secondaryName,
    ).joinToString(" / ").ifBlank { "未探测媒体信息" }

    return FormattedVersionRow(
        leadingText = leadingText,
        videoRange = version.videoRange,
        dvProfile = version.dvProfile,
        trailingText = audio,
        primaryText = primaryText,
        secondaryText = secondaryText,
    )
}

/** 格式化详情页音轨胶囊文案：「国语/粤语/语言 · 编码 声道」（自动去重）。 */
fun formatAudioTrackCapsuleLabel(track: MediaAudioTrack): String {
    val rawTitle = track.title?.trim().orEmpty()
    val lowerTitle = rawTitle.lowercase()
    val langLabel = when {
        "粤语" in rawTitle || "广东话" in rawTitle || "cantonese" in lowerTitle -> "粤语"
        "国语" in rawTitle || "普通话" in rawTitle || "mandarin" in lowerTitle -> "国语"
        else -> formatTrackLanguageName(track.language)
    }
    val codec = track.codec?.trim()?.takeIf { it.isNotEmpty() }
    val layout = track.channelLayout?.trim()?.takeIf { it.isNotEmpty() }
    val techParts = buildList {
        if (codec != null) add(codec)
        if (layout != null && (codec == null || layout !in codec)) add(layout)
    }
    val tech = techParts.joinToString(" ")
    val head = langLabel
        ?: rawTitle.takeIf { it.isNotEmpty() && it != codec && it != tech }
        ?: "音轨 ${track.audioOrderIndex + 1}"
    return if (tech.isNotBlank() && tech.lowercase() !in head.lowercase()) "$head · $tech" else head
}

private fun formatBitrateShort(bps: Long): String =
    if (bps >= 1_000_000L) String.format(java.util.Locale.ROOT, "%.1f Mbps", bps / 1_000_000.0)
    else "${(bps / 1_000L).coerceAtLeast(1L)} kbps"

private fun formatFileSizeShort(bytes: Long): String {
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    return when {
        gb >= 1.0 -> "${String.format(java.util.Locale.ROOT, "%.2f", gb).trimEnd('0').trimEnd('.')} GB"
        bytes >= 1024L * 1024L -> "${bytes / (1024 * 1024)} MB"
        else -> "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    }
}

/** 全屏媒体信息页中的单个规格键值对卡片。 */
@Immutable
data class DetailsMediaSpecTile(
    val label: String,
    val value: String,
)

/** 全屏媒体信息页中的结构化音轨条目（audioOrderIndex >= 0 时支持点选同步切换）。 */
@Immutable
data class DetailsMediaAudioItem(
    val audioOrderIndex: Int,
    val languageLabel: String,
    val codecLabel: String?,
    val isAtmos: Boolean,
    val isDefault: Boolean,
    val isForced: Boolean,
    val subtitleLine: String,
)

/** 全屏媒体信息页中的结构化字幕条目。 */
@Immutable
data class DetailsMediaSubtitleItem(
    val streamIndex: Int,
    val languageLabel: String,
    val title: String?,
    val codecLabel: String?,
    val isExternal: Boolean,
    val isDefault: Boolean,
    val isForced: Boolean,
)

/** 详情页全屏媒体信息浮层的结构化展示模型。 */
@Immutable
data class DetailsMediaInfoSpec(
    val summaryPill: String?,
    val resolutionHeader: String?,
    val dvNotice: String?,
    val dvNoticeIsWarning: Boolean,
    val videoTiles: List<DetailsMediaSpecTile>,
    val audioTracks: List<DetailsMediaAudioItem>,
    val subtitleTracks: List<DetailsMediaSubtitleItem>,
    val fileName: String?,
    val filePath: String?,
)

private fun formatAspectRatioLabel(width: Int?, height: Int?): String? {
    if (width == null || height == null || width <= 0 || height <= 0) return null
    val ratio = width.toDouble() / height.toDouble()
    return when {
        kotlin.math.abs(ratio - 16.0 / 9.0) < 0.04 -> "16:9"
        kotlin.math.abs(ratio - 4.0 / 3.0) < 0.04 -> "4:3"
        kotlin.math.abs(ratio - 16.0 / 10.0) < 0.04 -> "16:10"
        else -> String.format(java.util.Locale.ROOT, "%.2f:1", ratio)
    }
}

private fun resolveAudioLanguageLabel(track: MediaAudioTrack, fallbackIndex: Int): String {
    val rawTitle = track.title?.trim().orEmpty()
    val lowerTitle = rawTitle.lowercase()
    return when {
        "粤语" in rawTitle || "广东话" in rawTitle || "cantonese" in lowerTitle -> "粤语"
        "国语" in rawTitle || "普通话" in rawTitle || "mandarin" in lowerTitle -> "国语"
        else -> formatTrackLanguageName(track.language)
            ?: rawTitle.takeIf { it.isNotEmpty() && it != track.codec?.trim() }
            ?: "音轨 ${fallbackIndex + 1}"
    }
}

/**
 * 构建详情页全屏媒体信息浮层的结构化展示模型：
 * 包含顶栏摘要、视频规格参数卡、DV 兼容提示、可点选音轨列表、字幕列表与底部低调文件信息。
 */
fun formatDetailsMediaInfo(
    item: LibraryItem,
    activeVersion: MediaVersion? = item.mediaVersions.firstOrNull(),
): DetailsMediaInfoSpec? {
    val ver = activeVersion ?: item.mediaVersions.firstOrNull()
    if (ver == null) {
        val fallbackRange = formatDetailedDynamicRangeLabel(item.videoRange, item.dvProfile)
        val tiles = buildList {
            item.resolution?.trim()?.takeIf { it.isNotEmpty() }?.let { add(DetailsMediaSpecTile("分辨率", it)) }
            fallbackRange?.let { add(DetailsMediaSpecTile("动态范围", it)) }
        }
        val fallbackAudio = item.audioSummary?.trim()?.takeIf { it.isNotEmpty() }?.let { summary ->
            listOf(
                DetailsMediaAudioItem(
                    audioOrderIndex = -1,
                    languageLabel = "默认音轨",
                    codecLabel = summary.replace("|", "").replace(Regex("\\s+"), " ").trim(),
                    isAtmos = "atmos" in summary.lowercase(),
                    isDefault = true,
                    isForced = false,
                    subtitleLine = "",
                ),
            )
        }.orEmpty()
        if (tiles.isEmpty() && fallbackAudio.isEmpty()) return null
        return DetailsMediaInfoSpec(
            summaryPill = null,
            resolutionHeader = item.resolution?.trim()?.takeIf { it.isNotEmpty() },
            dvNotice = null,
            dvNoticeIsWarning = false,
            videoTiles = tiles,
            audioTracks = fallbackAudio,
            subtitleTracks = emptyList(),
            fileName = null,
            filePath = null,
        )
    }

    val containerLabel = ver.container?.trim()?.takeIf { it.isNotEmpty() && !it.equals("strm", ignoreCase = true) }?.uppercase()
    val sizeLabel = ver.sizeBytes?.takeIf { it > 0L }?.let(::formatFileSizeShort)
    val totalBitrateLabel = ver.bitrate?.takeIf { it > 0L }?.let(::formatBitrateShort)
    val summaryPill = listOfNotNull(containerLabel, sizeLabel, totalBitrateLabel)
        .joinToString(" · ")
        .takeIf { it.isNotBlank() }

    val dimensions = if (ver.videoWidth != null && ver.videoHeight != null && ver.videoWidth > 0 && ver.videoHeight > 0) {
        "${ver.videoWidth}×${ver.videoHeight}"
    } else null
    val aspect = formatAspectRatioLabel(ver.videoWidth, ver.videoHeight)
    val resolutionHeader = listOfNotNull(dimensions, aspect).joinToString(" · ").takeIf { it.isNotBlank() }
        ?: ver.resolution?.trim()?.takeIf { it.isNotEmpty() }

    val effectiveDvProfile = normalizeDvProfile(ver.dvProfile ?: item.dvProfile)
    val dvRisk = classifyDvProfileRisk(effectiveDvProfile)
    val dvNotice = when (dvRisk) {
        DvProfileRisk.WARN -> "DV P$effectiveDvProfile · 设备不支持双层时自动安全回退 HDR10 基础层"
        DvProfileRisk.INFO -> "DV P$effectiveDvProfile · 单层杜比视界（无 HDR10 兼容层）"
        else -> null
    }
    val dvNoticeIsWarning = dvRisk == DvProfileRisk.WARN

    val profileLevel = listOfNotNull(
        ver.videoProfile?.trim()?.takeIf { it.isNotEmpty() },
        ver.videoLevel?.trim()?.takeIf { it.isNotEmpty() },
    ).joinToString(" · ").takeIf { it.isNotBlank() }
    val codecValue = ver.videoCodec?.trim()?.takeIf { it.isNotEmpty() }?.let { codec ->
        if (profileLevel != null) "$codec ($profileLevel)" else codec
    } ?: profileLevel
    val resValue = listOfNotNull(
        dimensions,
        ver.resolution?.trim()?.takeIf { it.isNotEmpty() },
    ).joinToString(" · ").takeIf { it.isNotBlank() }
    val fpsLabel = ver.videoFrameRate?.takeIf { it > 0f }?.let { fps ->
        val rounded = kotlin.math.round(fps)
        if (kotlin.math.abs(fps - rounded) < 0.02f) "${rounded.toInt()} fps"
        else String.format(java.util.Locale.ROOT, "%.2f fps", fps)
    }
    val bitDepthLabel = ver.videoBitDepth?.takeIf { it > 0 }?.let { "${it}-bit" }
    val fpsAndDepth = listOfNotNull(fpsLabel, bitDepthLabel).joinToString(" · ").takeIf { it.isNotBlank() }
    val rangeValue = formatDetailedDynamicRangeLabel(ver.videoRange ?: item.videoRange, effectiveDvProfile)
    val videoBitrateLabel = ver.videoBitrate?.takeIf { it > 0L }?.let(::formatBitrateShort)
    val containerAndSize = listOfNotNull(containerLabel, sizeLabel).joinToString(" · ").takeIf { it.isNotBlank() }

    val videoTiles = buildList {
        codecValue?.let { add(DetailsMediaSpecTile("视频编码", it)) }
        resValue?.let { add(DetailsMediaSpecTile("分辨率", it)) }
        fpsAndDepth?.let { add(DetailsMediaSpecTile("帧率 / 色深", it)) }
        rangeValue?.let { add(DetailsMediaSpecTile("动态范围", it)) }
        ver.videoColorSpace?.trim()?.takeIf { it.isNotEmpty() }?.let { add(DetailsMediaSpecTile("色域 / 传输", it)) }
        videoBitrateLabel?.let { add(DetailsMediaSpecTile("视频码率", it)) }
        containerAndSize?.let { add(DetailsMediaSpecTile("封装 / 体积", it)) }
        totalBitrateLabel?.let { add(DetailsMediaSpecTile("平均总码率", it)) }
    }

    val audioTracks = if (ver.audioTracks.isNotEmpty()) {
        ver.audioTracks.mapIndexed { idx, track ->
            val langLabel = resolveAudioLanguageLabel(track, idx)
            val rawCodec = track.codec?.trim()?.takeIf { it.isNotEmpty() }
            val rawTitle = track.title?.trim()?.takeIf { it.isNotEmpty() }
            val isAtmos = (rawTitle?.contains("atmos", ignoreCase = true) == true) ||
                (rawCodec?.contains("atmos", ignoreCase = true) == true)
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
            val cleanedCodec = rawCodec?.replace(Regex("(?i)\\s*atmos\\s*"), " ")?.trim()?.takeIf { it.isNotEmpty() }
            val codecParts = buildList {
                if (cleanedCodec != null) add(cleanedCodec)
                if (ch != null && (cleanedCodec == null || ch !in cleanedCodec)) add(ch)
            }
            val codecLabel = codecParts.joinToString(" ").takeIf { it.isNotBlank() }
            val br = track.bitrate?.takeIf { it > 0L }?.let(::formatBitrateShort)
            val sr = track.sampleRate?.takeIf { it > 0 }?.let { hz ->
                if (hz % 1000 == 0) "${hz / 1000} kHz" else String.format(java.util.Locale.ROOT, "%.1f kHz", hz / 1000.0)
            }
            val extraTitle = rawTitle?.takeIf {
                !it.equals(langLabel, ignoreCase = true) &&
                    !it.equals(codecLabel, ignoreCase = true) &&
                    !it.equals(rawCodec, ignoreCase = true)
            }
            val subtitleLine = listOfNotNull(br, sr, extraTitle).joinToString(" · ")
            DetailsMediaAudioItem(
                audioOrderIndex = track.audioOrderIndex,
                languageLabel = langLabel,
                codecLabel = codecLabel,
                isAtmos = isAtmos,
                isDefault = track.isDefault,
                isForced = track.isForced,
                subtitleLine = subtitleLine,
            )
        }
    } else {
        listOfNotNull((ver.audioSummary ?: item.audioSummary)?.trim()?.takeIf { it.isNotEmpty() }).map { summary ->
            DetailsMediaAudioItem(
                audioOrderIndex = -1,
                languageLabel = "默认音轨",
                codecLabel = summary.replace("|", "").replace(Regex("\\s+"), " ").trim(),
                isAtmos = "atmos" in summary.lowercase(),
                isDefault = true,
                isForced = false,
                subtitleLine = "",
            )
        }
    }

    val subtitleTracks = when {
        ver.subtitleTracks.isNotEmpty() -> ver.subtitleTracks.mapIndexed { idx, sub ->
            val lang = formatTrackLanguageName(sub.language)
            val rawTitle = sub.title?.trim()?.takeIf { it.isNotEmpty() }
            val langLabel = lang ?: rawTitle ?: "字幕 ${idx + 1}"
            val cleanTitle = rawTitle?.takeIf { !it.equals(langLabel, ignoreCase = true) }
            val codecLabel = sub.codec?.trim()?.takeIf { it.isNotEmpty() }?.uppercase()
            DetailsMediaSubtitleItem(
                streamIndex = sub.streamIndex,
                languageLabel = langLabel,
                title = cleanTitle,
                codecLabel = codecLabel,
                isExternal = sub.isExternal,
                isDefault = sub.isDefault,
                isForced = sub.isForced,
            )
        }
        ver.externalSubtitles.isNotEmpty() -> ver.externalSubtitles.mapIndexed { idx, ext ->
            val lang = formatTrackLanguageName(ext.language)
            val rawTitle = ext.title.trim().takeIf { it.isNotEmpty() }
            val langLabel = lang ?: rawTitle ?: "字幕 ${idx + 1}"
            val cleanTitle = rawTitle?.takeIf { !it.equals(langLabel, ignoreCase = true) }
            DetailsMediaSubtitleItem(
                streamIndex = ext.index,
                languageLabel = langLabel,
                title = cleanTitle,
                codecLabel = ext.codec.trim().takeIf { it.isNotEmpty() }?.uppercase(),
                isExternal = true,
                isDefault = false,
                isForced = false,
            )
        }
        else -> emptyList()
    }

    val fileName = ver.fileName?.trim()?.takeIf { it.isNotEmpty() }
        ?: ver.name.trim().takeIf { it.isNotEmpty() && it != "默认片源" }
    val filePath = ver.filePath?.trim()?.takeIf { it.isNotEmpty() && it != fileName }

    return DetailsMediaInfoSpec(
        summaryPill = summaryPill,
        resolutionHeader = resolutionHeader,
        dvNotice = dvNotice,
        dvNoticeIsWarning = dvNoticeIsWarning,
        videoTiles = videoTiles,
        audioTracks = audioTracks,
        subtitleTracks = subtitleTracks,
        fileName = fileName,
        filePath = filePath,
    )
}
