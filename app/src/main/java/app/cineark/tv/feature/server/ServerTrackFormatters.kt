package app.cineark.tv.feature.server

import app.cineark.tv.core.model.formatDynamicRangeLabel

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

/** 格式化详情页视频版本胶囊文案：「分辨率 · 动态范围 · 码率」（缺失项自动省略）。 */
internal fun formatVersionCapsuleLabel(version: MediaVersion): String {
    val bitrateText = version.bitrate?.takeIf { it > 0L }?.let { bps ->
        if (bps >= 1_000_000L) String.format(java.util.Locale.ROOT, "%.1f Mbps", bps / 1_000_000.0)
        else "${bps / 1_000L} kbps"
    }
    val parts = listOfNotNull(
        version.resolution?.trim()?.takeIf { it.isNotEmpty() },
        formatDynamicRangeLabel(version.videoRange, version.dvProfile),
        bitrateText,
    )
    return if (parts.isNotEmpty()) parts.joinToString(" · ") else version.name.ifBlank { "默认版本" }
}

/** 格式化详情页音轨胶囊文案：「国语/粤语/语言 · 编码 声道」（自动去重）。 */
internal fun formatAudioTrackCapsuleLabel(track: MediaAudioTrack): String {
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
