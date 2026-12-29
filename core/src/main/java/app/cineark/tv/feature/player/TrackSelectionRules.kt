package app.cineark.tv.feature.player

import androidx.media3.ui.AspectRatioFrameLayout
import app.cineark.tv.core.player.db.SeriesPlaybackPreference
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.core.model.formatDynamicRangeLabel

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



/** 将音轨 MIME / codecs 转换为简洁可读编码名。 */
internal fun formatAudioCodecLabel(mimeType: String?, codecs: String?): String? {
    val raw = listOfNotNull(mimeType, codecs).joinToString(" ").lowercase()
    return when {
        "true-hd" in raw || "truehd" in raw -> "TrueHD"
        "eac3" in raw || "ec-3" in raw || "ddp" in raw -> "EAC3"
        "ac3" in raw || "ac-3" in raw -> "AC3"
        "dts.uhd" in raw || "dts-uhd" in raw || "dts_uhd" in raw || "dts:x" in raw || "dtsx" in raw -> "DTS:X"
        ("dts" in raw && "profile=lbr" in raw) || "dtse" in raw || "dts-express" in raw -> "DTS Express"
        "dts.hd" in raw || "dts-hd" in raw || "dts_hd" in raw || "dtshd" in raw || "dtsh" in raw || "dtsl" in raw -> "DTS-HD"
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
fun formatChannelLayout(channelCount: Int): String? = when {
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
data class PreferredAudioSpec(
    val audioOrderIndex: Int,
    val language: String? = null,
    val channels: Int? = null,
    val codec: String? = null,
    val requireLanguageMatchWhenSpecified: Boolean = false,
)

/** ExoPlayer 展平音轨候选摘要（用于与详情页预选音轨匹配）。 */
internal data class AudioTrackMatchCandidate(
    val flatIndex: Int,
    val language: String? = null,
    val channels: Int = 0,
    val codecLabel: String? = null,
)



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
        "truehd" in lower || "true-hd" in lower -> "truehd"
        "dts:x" in lower || "dtsx" in lower || "dts.uhd" in lower || "dts-uhd" in lower || "dts_uhd" in lower -> "dts-x"
        ("dts" in lower && ("lbr" in lower || "express" in lower)) || "dtse" in lower -> "dts-express"
        "dts-hd" in lower || "dtshd" in lower || "dts.hd" in lower || "dts_hd" in lower || "dtsh" in lower || "dtsl" in lower -> "dts-hd"
        "dts" in lower -> "dts"
        "flac" in lower -> "flac"
        "eac3" in lower || "ec-3" in lower || "dd+" in lower || "ddp" in lower -> "eac3"
        "ac3" in lower || "ac-3" in lower || lower == "dd" -> "ac3"
        "opus" in lower -> "opus"
        "aac" in lower -> "aac"
        "pcm" in lower -> "pcm"
        else -> lower
    }
}

/** 轨道顺序可能在解封装后改变。先匹配语言及编码、声道，条件相同时才用原序号。 */
internal fun matchExoAudioTrackIndex(
    tracks: List<AudioTrackMatchCandidate>,
    preferred: PreferredAudioSpec,
): Int? {
    if (tracks.isEmpty()) return null
    val prefLang = normalizeMatchLang(preferred.language)
    val prefCodec = normalizeMatchCodec(preferred.codec)

    val byOrder = tracks.firstOrNull { it.flatIndex == preferred.audioOrderIndex }
        ?: tracks.getOrNull(preferred.audioOrderIndex)

    if (preferred.requireLanguageMatchWhenSpecified && prefLang != null) {
        val anyLangMatch = tracks.any { normalizeMatchLang(it.language) == prefLang }
        val allHaveKnownDifferentLang = tracks.all {
            val cl = normalizeMatchLang(it.language)
            cl != null && cl != prefLang
        }
        if (!anyLangMatch && allHaveKnownDifferentLang) {
            return null
        }
    }

    var best: AudioTrackMatchCandidate? = null
    var bestScore = -1
    for (cand in tracks) {
        val candLang = normalizeMatchLang(cand.language)
        if (preferred.requireLanguageMatchWhenSpecified && prefLang != null && candLang != null && candLang != prefLang) {
            continue
        }
        val candCodec = normalizeMatchCodec(cand.codecLabel)
        var score = 0
        if (prefLang != null && candLang == prefLang) score += 100
        if (preferred.channels != null && preferred.channels > 0 && cand.channels == preferred.channels) score += 30
        if (prefCodec != null && candCodec != null) {
            score += when {
                // DTS 子类型优先于声道数（设备可能只报告核心层声道数），语言仍优先。
                candCodec == prefCodec && prefCodec.startsWith("dts") -> 60
                candCodec == prefCodec -> 20
                // MKV 中的 DTS:X 在 Media3 侧常以 audio/vnd.dts.hd 暴露，匹配时优先于普通 DTS Core。
                prefCodec == "dts-x" && candCodec == "dts-hd" -> 45
                prefCodec.startsWith("dts") && candCodec.startsWith("dts") -> 5
                else -> 0
            }
        }
        if (cand == byOrder) score += 1
        if (score > bestScore) {
            bestScore = score
            best = cand
        }
    }
    return best?.flatIndex
}

/** 按剧集（或单部影片）生成稳定的播放偏好记忆键，跨集/跨季共享同一剧集偏好。 */
fun resolveSeriesPreferenceKey(item: LibraryItem): String {
    val sid = item.seriesId?.trim()?.takeIf { it.isNotEmpty() }
    if (sid != null) return "series:$sid"
    if (item.type == ItemType.SERIES && item.id.isNotBlank()) return "series:${item.id}"
    if (item.type == ItemType.EPISODE) {
        val sName = item.seriesName?.trim()?.takeIf { it.isNotEmpty() }
        if (sName != null) return "series_name:$sName"
    }
    return "item:${item.id}"
}

/** 按剧集记忆的字幕偏好描述（支持记忆「关闭字幕」或按语言/字幕组签名/内外挂属性跨集自动匹配）。 */
data class PreferredSubtitleSpec(
    val disabled: Boolean = false,
    val language: String? = null,
    val label: String? = null,
    val isExternal: Boolean? = null,
)

private val SUBTITLE_EPISODE_STRIP_REGEX = Regex(
    "(?i)(s\\d{1,2}\\s*e\\d{1,4}|ep?\\s*\\d{1,4}|第\\s*\\d{1,4}\\s*[集话話期]|\\[\\d{1,4}]|\\.(ass|ssa|srt|vtt|sup|sub)$|\\b\\d{1,4}\\b)",
)
private val SUBTITLE_NON_WORD_REGEX = Regex("[^\\p{L}\\p{N}]+")

internal fun normalizeSubtitleGroupSignature(label: String?): String {
    val raw = label?.trim()?.lowercase().orEmpty()
    if (raw.isEmpty()) return ""
    return raw
        .replace(SUBTITLE_EPISODE_STRIP_REGEX, " ")
        .replace(SUBTITLE_NON_WORD_REGEX, " ")
        .trim()
}

internal fun classifySubtitleVariant(language: String?, label: String?): String? {
    val text = "${language.orEmpty()} ${label.orEmpty()}".lowercase()
    val isSimplified = "zh-cn" in text || "zh_cn" in text || "zh-hans" in text || "zh_hans" in text ||
        "cmn-hans" in text || "hans" in text || "简体" in text || "简中" in text ||
        "简英" in text || "简日" in text || WORD_SC_REGEX.containsMatchIn(text)
    val isTraditional = "zh-tw" in text || "zh_tw" in text || "zh-hk" in text || "zh_hk" in text ||
        "zh-mo" in text || "zh-hant" in text || "zh_hant" in text || "hant" in text ||
        "繁体" in text || "繁中" in text || "繁英" in text || "繁日" in text || "big5" in text ||
        WORD_TC_REGEX.containsMatchIn(text)
    val isBilingual = "双语" in text || "简英" in text || "繁英" in text || "中英" in text ||
        "bilingual" in text || "chs&eng" in text || "chs+eng" in text || "cht&eng" in text ||
        (("简" in text || "繁" in text || "中" in text) && "英" in text)
    return when {
        isBilingual && isSimplified && !isTraditional -> "bilingual_sc"
        isBilingual && isTraditional && !isSimplified -> "bilingual_tc"
        isBilingual -> "bilingual"
        isSimplified && !isTraditional -> "zh_hans"
        isTraditional && !isSimplified -> "zh_hant"
        WORD_ZH_REGEX.containsMatchIn(text) || "中文" in text || "国语" in text || "汉语" in text -> "zh"
        WORD_EN_REGEX.containsMatchIn(text) || "english" in text || "英文" in text || "英语" in text -> "en"
        "日文" in text || "日语" in text || "japanese" in text -> "ja"
        else -> normalizeMatchLang(language)
    }
}

internal fun matchPreferredSubtitleTrackIndex(
    tracks: List<SubtitleTrackCandidate>,
    preferred: PreferredSubtitleSpec,
): Int? {
    if (preferred.disabled || tracks.isEmpty()) return null
    val prefVariant = classifySubtitleVariant(preferred.language, preferred.label)
    val prefSig = normalizeSubtitleGroupSignature(preferred.label)
    val prefTokens = prefSig.split(' ').filter { it.length >= 2 }.toSet()

    var best: SubtitleTrackCandidate? = null
    var bestScore = Int.MIN_VALUE
    for (cand in tracks) {
        val candVariant = classifySubtitleVariant(cand.language, cand.label)
        val candSig = normalizeSubtitleGroupSignature(cand.label)
        var score = 0
        if (prefVariant != null && candVariant != null) {
            score += when {
                candVariant == prefVariant -> 100
                (prefVariant == "bilingual_sc" && (candVariant == "zh_hans" || candVariant == "bilingual")) ||
                    (candVariant == "bilingual_sc" && (prefVariant == "zh_hans" || prefVariant == "bilingual")) -> 65
                (prefVariant == "bilingual_tc" && (candVariant == "zh_hant" || candVariant == "bilingual")) ||
                    (candVariant == "bilingual_tc" && (prefVariant == "zh_hant" || prefVariant == "bilingual")) -> 65
                (prefVariant == "zh" && candVariant.startsWith("zh")) ||
                    (candVariant == "zh" && prefVariant.startsWith("zh")) -> 70
                else -> -200
            }
        }
        if (prefSig.isNotEmpty() && candSig.isNotEmpty()) {
            if (candSig == prefSig) {
                score += 120
            } else if (prefTokens.isNotEmpty()) {
                val candTokens = candSig.split(' ').filter { it.length >= 2 }.toSet()
                val overlap = prefTokens.intersect(candTokens).size
                if (overlap * 2 >= prefTokens.size) {
                    score += 55
                }
            }
        }
        if (preferred.isExternal != null && cand.isExternal == preferred.isExternal) {
            score += 30
        }
        if (score > bestScore) {
            bestScore = score
            best = cand
        }
    }
    return best?.takeIf { bestScore >= 60 }?.index
}

fun SeriesPlaybackPreference.toPreferredAudioSpec(): PreferredAudioSpec? {
    if (audioLanguage == null && audioCodec == null && audioChannels == null && audioOrderIndex == null) return null
    return PreferredAudioSpec(
        audioOrderIndex = audioOrderIndex ?: 0,
        language = audioLanguage,
        channels = audioChannels,
        codec = audioCodec,
        requireLanguageMatchWhenSpecified = true,
    )
}

fun SeriesPlaybackPreference.toPreferredSubtitleSpec(): PreferredSubtitleSpec? {
    if (subtitleDisabled == true) return PreferredSubtitleSpec(disabled = true)
    if (subtitleLanguage == null && subtitleLabel == null && subtitleIsExternal == null) return null
    return PreferredSubtitleSpec(
        disabled = false,
        language = subtitleLanguage,
        label = subtitleLabel,
        isExternal = subtitleIsExternal,
    )
}

