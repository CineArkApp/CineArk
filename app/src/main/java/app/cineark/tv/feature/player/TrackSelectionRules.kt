package app.cineark.tv.feature.player

import androidx.media3.ui.AspectRatioFrameLayout
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.intro.IntroKind
import app.cineark.tv.feature.intro.IntroSegment
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.formatDynamicRangeLabel

/** 字幕候选轨道摘要（用于首选字幕版本自动匹配）。 */
internal data class SubtitleTrackCandidate(
    val index: Int,
    val language: String?,
    val label: String?,
    val isExternal: Boolean,
    val isDefault: Boolean = false,
)

private val WORD_SC_REGEX = Regex("\\b(sc|chs)\\b")
private val WORD_TC_REGEX = Regex("\\b(tc|cht)\\b")
private val WORD_ZH_REGEX = Regex("\\b(zh|chi|zho|cmn)\\b")
private val WORD_EN_REGEX = Regex("\\b(en|eng|en-us|en-gb)\\b")

/**
 * 首选字幕匹配（对齐设置页「首选字幕版本」：支持自动 / 关闭 / 多选优先级列表「简体中文,双语,繁体中文,英文」）。
 * 「自动」默认优先简体中文，多选按勾选顺序依次匹配，同优先级下外挂字幕高于内封字幕。
 */
internal fun selectPreferredSubtitleTrackIndex(
    tracks: List<SubtitleTrackCandidate>,
    subtitleEnabled: Boolean,
    preferredVersion: String,
): Int? {
    val pref = preferredVersion.trim()
    val tokens = pref.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
    val isOff = pref == "关闭" || (tokens.size == 1 && tokens[0] == "关闭")
    if (!subtitleEnabled || isOff) return null
    if (tracks.isEmpty()) return null

    val effectiveTokens = tokens.filterNot { it == "自动" || it == "关闭" }
    val isAuto = effectiveTokens.isEmpty()

    fun score(c: SubtitleTrackCandidate): Int {
        val text = "${c.language.orEmpty()} ${c.label.orEmpty()}".lowercase()
        val isSimplified = "zh-cn" in text || "zh_cn" in text || "zh-hans" in text || "zh_hans" in text ||
            "cmn-hans" in text || "hans" in text || "简体" in text || "简中" in text ||
            "简英" in text || "简日" in text || "简繁" in text || WORD_SC_REGEX.containsMatchIn(text)
        val isTraditional = "zh-tw" in text || "zh_tw" in text || "zh-hk" in text || "zh_hk" in text ||
            "zh-mo" in text || "zh-hant" in text || "zh_hant" in text || "hant" in text ||
            "繁体" in text || "繁中" in text || "繁英" in text || "big5" in text || WORD_TC_REGEX.containsMatchIn(text)
        val isGenericZh = WORD_ZH_REGEX.containsMatchIn(text) || "中文" in text || "国语" in text ||
            "汉语" in text || "华语" in text || "双语" in text
        val isEnglish = WORD_EN_REGEX.containsMatchIn(text) || "english" in text || "英文" in text || "英语" in text
        val isBilingual = "双语" in text || "简英" in text || "繁英" in text || "中英" in text ||
            "bilingual" in text || "chs&eng" in text || "chs+eng" in text || "cht&eng" in text ||
            (("简" in text || "繁" in text || "中" in text) && "英" in text)

        val base = if (isAuto) {
            when {
                isSimplified -> 300
                isGenericZh && !isTraditional -> 200
                isTraditional -> 100
                c.isDefault -> 20
                else -> 0
            }
        } else {
            var best = 0
            effectiveTokens.forEachIndexed { idx, tok ->
                val tier = (300 - idx * 30).coerceAtLeast(100)
                val tokScore = when (tok) {
                    "简体中文" -> when {
                        isSimplified -> tier
                        isGenericZh && !isTraditional -> (tier - 40).coerceAtLeast(80)
                        else -> 0
                    }
                    "双语" -> if (isBilingual) tier else 0
                    "繁体中文" -> when {
                        isTraditional -> tier
                        isGenericZh && !isSimplified -> (tier - 40).coerceAtLeast(80)
                        else -> 0
                    }
                    "英文" -> when {
                        isEnglish -> tier
                        isBilingual -> (tier - 80).coerceAtLeast(60)
                        else -> 0
                    }
                    else -> if (tok.lowercase() in text) tier else 0
                }
                if (tokScore > best) best = tokScore
            }
            if (best > 0) best else if (c.isDefault) 20 else 0
        }
        val extBonus = if (c.isExternal && base >= 100) 30 else if (c.isExternal) 5 else 0
        return base + extBonus
    }

    return tracks.maxByOrNull(::score)?.index
}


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

/** 将音轨 MIME / codecs 转换为简洁可读编码名。 */
internal fun formatAudioCodecLabel(mimeType: String?, codecs: String?): String? {
    val raw = listOfNotNull(mimeType, codecs).joinToString(" ").lowercase()
    return when {
        "true-hd" in raw || "truehd" in raw -> "TrueHD"
        "eac3" in raw || "ec-3" in raw || "ddp" in raw -> "EAC3"
        "ac3" in raw || "ac-3" in raw -> "AC3"
        "dts" in raw -> "DTS"
        "flac" in raw -> "FLAC"
        "opus" in raw -> "Opus"
        "mp4a" in raw || "aac" in raw -> "AAC"
        "mpeg" in raw || "mp3" in raw -> "MP3"
        "vorbis" in raw -> "Vorbis"
        "raw" in raw || "pcm" in raw -> "PCM"
        !mimeType.isNullOrBlank() -> mimeType.substringAfterLast('/').uppercase()
        else -> null
    }
}

/** 将声道数转换为标准声道布局文案。 */
internal fun formatChannelLayout(channelCount: Int): String? = when {
    channelCount <= 0 -> null
    channelCount == 1 -> "单声道"
    channelCount == 2 -> "2.0"
    channelCount == 6 -> "5.1"
    channelCount == 8 -> "7.1"
    else -> "$channelCount.0"
}

/** 为重复的轨道标签追加 #1 / #2 后缀，避免同名条目无法区分。 */
internal fun disambiguateTrackLabels(rawLabels: List<String>): List<String> {
    val totals = rawLabels.groupingBy { it }.eachCount()
    val seen = mutableMapOf<String, Int>()
    return rawLabels.map { label ->
        if ((totals[label] ?: 0) > 1) {
            val next = (seen[label] ?: 0) + 1
            seen[label] = next
            "$label #$next"
        } else {
            label
        }
    }
}


/** 详情页起播前预选音轨意图（透传到播放器首帧轨道就绪时自动锁定）。 */
internal data class PreferredAudioSpec(
    val audioOrderIndex: Int,
    val language: String? = null,
    val channels: Int? = null,
    val codec: String? = null,
)

/** ExoPlayer 展平音轨候选摘要（用于与详情页预选音轨匹配）。 */
internal data class AudioTrackMatchCandidate(
    val flatIndex: Int,
    val language: String? = null,
    val channels: Int = 0,
    val codecLabel: String? = null,
)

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

private fun normalizeMatchLang(raw: String?): String? {
    val norm = raw?.trim()?.lowercase()?.replace('_', '-').orEmpty()
    if (norm.isBlank() || norm == "und" || norm == "unknown") return null
    return when {
        norm.startsWith("zh") || norm in setOf("chi", "zho", "cmn", "chs", "cht", "sc", "tc") -> "zh"
        norm.startsWith("en") || norm == "eng" -> "en"
        norm.startsWith("ja") || norm == "jpn" -> "ja"
        norm.startsWith("ko") || norm == "kor" -> "ko"
        norm.startsWith("fr") || norm in setOf("fra", "fre") -> "fr"
        norm.startsWith("de") || norm in setOf("deu", "ger") -> "de"
        norm.startsWith("es") || norm == "spa" -> "es"
        norm.startsWith("ru") || norm == "rus" -> "ru"
        else -> norm.substringBefore('-')
    }
}

private fun normalizeMatchCodec(raw: String?): String? {
    val lower = raw?.trim()?.lowercase().orEmpty()
    if (lower.isBlank()) return null
    return when {
        "truehd" in lower -> "truehd"
        "dts" in lower -> "dts"
        "flac" in lower -> "flac"
        "eac3" in lower || "dd+" in lower || "ddp" in lower -> "eac3"
        "ac3" in lower || lower == "dd" -> "ac3"
        "opus" in lower -> "opus"
        "aac" in lower -> "aac"
        "pcm" in lower -> "pcm"
        else -> lower
    }
}

/** 将详情页预选音轨匹配到 ExoPlayer 展平音轨索引：优先同序号直配，否则按语言/声道/编码打分。 */
internal fun matchExoAudioTrackIndex(
    tracks: List<AudioTrackMatchCandidate>,
    preferred: PreferredAudioSpec,
): Int? {
    if (tracks.isEmpty()) return null
    val prefLang = normalizeMatchLang(preferred.language)
    val prefCodec = normalizeMatchCodec(preferred.codec)

    val byOrder = tracks.firstOrNull { it.flatIndex == preferred.audioOrderIndex }
        ?: tracks.getOrNull(preferred.audioOrderIndex)
    if (byOrder != null) {
        val candLang = normalizeMatchLang(byOrder.language)
        if (prefLang == null || candLang == null || prefLang == candLang) {
            return byOrder.flatIndex
        }
    }

    var best: AudioTrackMatchCandidate? = null
    var bestScore = -1
    for (cand in tracks) {
        val candLang = normalizeMatchLang(cand.language)
        val candCodec = normalizeMatchCodec(cand.codecLabel)
        var score = 0
        if (prefLang != null && candLang == prefLang) score += 100
        if (preferred.channels != null && preferred.channels > 0 && cand.channels == preferred.channels) score += 30
        if (prefCodec != null && candCodec == prefCodec) score += 20
        if (cand.flatIndex == preferred.audioOrderIndex) score += 10
        if (score > bestScore) {
            bestScore = score
            best = cand
        }
    }
    return best?.flatIndex
}

