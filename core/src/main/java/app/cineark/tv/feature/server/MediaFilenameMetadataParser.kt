package app.cineark.tv.feature.server

internal data class ParsedFilenameAudio(
    val codec: String,
    val badgeCodec: String,
    val channelLayout: String?,
    val channels: Int?,
    val rank: Int,
) {
    val summary: String
        get() = listOfNotNull(codec, channelLayout).joinToString(" ")

    val badgeSummary: String
        get() = listOfNotNull(badgeCodec, channelLayout).joinToString(" | ")
}

private data class TitleStripResult(
    val stripped: String,
    val matchedTitle: Boolean,
)

private val MEDIA_EXT_REGEX =
    Regex("""(?i)\.(?:strm|mkv|mp4|m4v|ts|m2ts|avi|mov|wmv|flv|webm|iso|rmvb)$""")

private val LEADING_BRACKET_YEAR_REGEX =
    Regex("""^[\s._\-]*[\(\[（【]\s*(?:19|20)\d{2}\s*[\)\]）】]""")

private val LEADING_BARE_YEAR_REGEX =
    Regex("""^[\s._\-]+(?:19|20)\d{2}(?=$|[\s._\-–—:|/])""")

private val LEADING_SEP_REGEX =
    Regex("""^[\s._\-–—:|/]+""")

private val LEADING_EPISODE_PREFIX_REGEX =
    Regex("""(?i)^S\d{1,2}E\d{1,3}(?:[\s._\-–—]+E\d{1,3})*[\s._\-–—]+(.+)$""")

private val EMBY_CANONICAL_YEAR_DASH_REGEX =
    Regex("""^.+?[\s._]*[\(\[（【](?:19|20)\d{2}[\)\]）】]\s*[-–—]\s*(.+)$""")

private val LEADING_SPEC_TOKEN_REGEX =
    Regex("""(?i)^(?:4320[pi]|2160[pi]|1440[pi]|1080[pi]|720[pi]|576[pi]|480[pi]|8K|4K|2K|UHD|FHD)(?![A-Z0-9])""")

private val RES_8K_REGEX =
    Regex("""(?i)(?<![A-Z0-9])(?:4320[pi]|7680\s*[x×]\s*4320|8K)(?![A-Z0-9])""")

private val RES_4K_REGEX =
    Regex("""(?i)(?<![A-Z0-9])(?:2160[pi]|3840\s*[x×]\s*2160|4096\s*[x×]\s*2160|4K)(?![A-Z0-9])""")

private val RES_1440P_REGEX =
    Regex("""(?i)(?<![A-Z0-9])(?:1440[pi]|2560\s*[x×]\s*1440|QHD|2K)(?![A-Z0-9])""")

private val RES_1080P_REGEX =
    Regex("""(?i)(?<![A-Z0-9])(?:1080[pi]|1920\s*[x×]\s*1080|FHD)(?![A-Z0-9])""")

private val RES_720P_REGEX =
    Regex("""(?i)(?<![A-Z0-9])(?:720[pi]|1280\s*[x×]\s*720)(?![A-Z0-9])""")

private val RES_576P_REGEX =
    Regex("""(?i)(?<![A-Z0-9])576[pi](?![A-Z0-9])""")

private val RES_480P_REGEX =
    Regex("""(?i)(?<![A-Z0-9])480[pi](?![A-Z0-9])""")

private val RES_UHD_REGEX =
    Regex("""(?i)(?<![A-Z0-9])UHD(?![A-Z0-9])""")

private val DTS_BEFORE_UHD_REGEX =
    Regex("""(?i)(?<![A-Z0-9])DTS[.\-_\s]?$""")

private val CODEC_HEVC_REGEX =
    Regex("""(?i)(?<![A-Z0-9])(?:HEVC|H[.\-_\s]?265|X265|HEV1|HVC1|DVHE|DVH1)(?![A-Z0-9])""")

private val CODEC_AV1_REGEX =
    Regex("""(?i)(?<![A-Z0-9])(?:AV1|AV01|DAV1)(?![A-Z0-9])""")

private val CODEC_H264_REGEX =
    Regex("""(?i)(?<![A-Z0-9])(?:H[.\-_\s]?264|X264|AVC1?)(?![A-Z0-9])""")

private val CODEC_VP9_REGEX =
    Regex("""(?i)(?<![A-Z0-9])VP0?9(?![A-Z0-9])""")

private val CODEC_VC1_REGEX =
    Regex("""(?i)(?<![A-Z0-9])VC[.\-_]?1(?![A-Z0-9])""")

private val CODEC_MPEG2_REGEX =
    Regex("""(?i)(?<![A-Z0-9])MPEG[.\-_]?2(?![A-Z0-9])""")

private const val OPT_CH_LOOKAHEAD = """(?=(?:[.\-_\s]?(?:7\.2|7\.1|5\.1|2\.0|1\.0)(?:ch)?)?(?![A-Z0-9]))"""

private val AUDIO_ATMOS_TOKEN_REGEX =
    Regex("""(?i)(?<![A-Z0-9])(?:ATMOS|JOC)(?![A-Z0-9])""")

private val AUDIO_TRUEHD_REGEX =
    Regex("""(?i)(?<![A-Z0-9])(?:DOLBY[.\-_\s]?)?TRUE[.\-_\s]?HD$OPT_CH_LOOKAHEAD""")

private val AUDIO_DTS_X_REGEX =
    Regex("""(?i)(?<![A-Z0-9])(?:DTS[:.\-_\s]?X|DTS[.\-_]?UHD)$OPT_CH_LOOKAHEAD""")

private val AUDIO_DTS_HD_MA_REGEX =
    Regex("""(?i)(?<![A-Z0-9])(?:DTS[.\-_\s]?HD[.\-_\s]?MA|DTS[.\-_]?MA)$OPT_CH_LOOKAHEAD""")

private val AUDIO_DTS_HD_HRA_REGEX =
    Regex("""(?i)(?<![A-Z0-9])(?:DTS[.\-_\s]?HD[.\-_\s]?HRA|DTS[.\-_]?HRA)$OPT_CH_LOOKAHEAD""")

private val AUDIO_DTS_HD_REGEX =
    Regex("""(?i)(?<![A-Z0-9])DTS[.\-_\s]?HD$OPT_CH_LOOKAHEAD""")

private val AUDIO_DTS_REGEX =
    Regex("""(?i)(?<![A-Z0-9])DTS$OPT_CH_LOOKAHEAD""")

private val AUDIO_FLAC_REGEX =
    Regex("""(?i)(?<![A-Z0-9])FLAC$OPT_CH_LOOKAHEAD""")

private val AUDIO_PCM_REGEX =
    Regex("""(?i)(?<![A-Z0-9])L?PCM$OPT_CH_LOOKAHEAD""")

private val AUDIO_DDPA_REGEX =
    Regex("""(?i)(?<![A-Z0-9])DDPA$OPT_CH_LOOKAHEAD""")

private val AUDIO_DDP_REGEX =
    Regex("""(?i)(?<![A-Z0-9])(?:DD\+|DDP|E[.\-_]?AC[.\-_]?3|EC[.\-_]?3|DOLBY[.\-_\s]?DIGITAL[.\-_\s]?PLUS)$OPT_CH_LOOKAHEAD""")

private val AUDIO_DD_REGEX =
    Regex("""(?i)(?<![A-Z0-9])(?:AC[.\-_]?3|DOLBY[.\-_\s]?DIGITAL(?![.\-_\s]?PLUS)|DD(?=[.\-_\s]?(?:7\.2|7\.1|5\.1|2\.0|1\.0)(?:ch)?(?![A-Z0-9])))$OPT_CH_LOOKAHEAD""")

private val AUDIO_OPUS_REGEX =
    Regex("""(?i)(?<![A-Z0-9])OPUS$OPT_CH_LOOKAHEAD""")

private val AUDIO_AAC_REGEX =
    Regex("""(?i)(?<![A-Z0-9])AAC$OPT_CH_LOOKAHEAD""")

private val AUDIO_ATMOS_STANDALONE_REGEX =
    Regex("""(?i)(?<![A-Z0-9])(?:DOLBY[.\-_\s]?)?ATMOS$OPT_CH_LOOKAHEAD""")

private val TRAILING_CHANNEL_REGEX =
    Regex("""(?i)^(?:[.\-_\s/+]*(?:Dolby|Atmos|JOC|MA|HRA|HD|Core|Plus|Surround|Audio)){0,2}[.\-_\s/+]*(7\.2|7\.1|5\.1|2\.0|1\.0)(?:ch)?(?![A-Z0-9])""")

private val LEADING_CHANNEL_REGEX =
    Regex("""(?i)(?<![A-Z0-9])(7\.2|7\.1|5\.1|2\.0|1\.0)(?:ch)?[.\-_\s/+]*(?:(?:Dolby|Audio)[.\-_\s/+]*)?$""")

private fun isTitleSeparator(c: Char): Boolean =
    c.isWhitespace() || c in "._-–—:：/\\,，'’\"!！?？·•、"

/** 仅解码 URL 中的 %XX 百分号转义，保留字面 `+`（防止把 DD+ / HDR10+ 误转为空格）。 */
internal fun decodePercentEscapes(raw: String): String {
    if ('%' !in raw) return raw
    val out = StringBuilder(raw.length)
    val bytes = ByteArray(raw.length)
    var i = 0
    while (i < raw.length) {
        if (raw[i] == '%' && i + 2 < raw.length) {
            var byteLen = 0
            var j = i
            while (j + 2 < raw.length && raw[j] == '%') {
                val hi = Character.digit(raw[j + 1], 16)
                val lo = Character.digit(raw[j + 2], 16)
                if (hi < 0 || lo < 0) break
                bytes[byteLen++] = ((hi shl 4) or lo).toByte()
                j += 3
            }
            if (byteLen > 0) {
                out.append(String(bytes, 0, byteLen, Charsets.UTF_8))
                i = j
                continue
            }
        }
        out.append(raw[i])
        i++
    }
    return out.toString()
}

internal fun stripMediaFileExtension(raw: String): String {
    val trimmed = raw.trim()
    val stripped = MEDIA_EXT_REGEX.replace(trimmed, "").trim()
    return stripped.ifBlank { trimmed }
}

private fun matchTitlePrefixEnd(text: String, title: String): Int {
    var ti = 0
    var ri = 0
    while (ti < title.length && isTitleSeparator(title[ti])) ti++
    while (ri < text.length && isTitleSeparator(text[ri])) ri++
    var matchedCount = 0
    var lastMatchedChar = '\u0000'
    while (ti < title.length) {
        if (isTitleSeparator(title[ti])) {
            while (ti < title.length && isTitleSeparator(title[ti])) ti++
            while (ri < text.length && isTitleSeparator(text[ri])) ri++
            continue
        }
        if (ri >= text.length) return -1
        if (!title[ti].equals(text[ri], ignoreCase = true)) {
            if (matchedCount > 0 && isTitleSeparator(text[ri])) {
                ri++
                continue
            }
            return -1
        }
        lastMatchedChar = text[ri]
        matchedCount++
        ti++
        ri++
    }
    if (matchedCount == 0) return -1
    if (ri == text.length) return ri
    val next = text[ri]
    if (isTitleSeparator(next) || next in "([（【") return ri
    if (lastMatchedChar.code > 127 && LEADING_SPEC_TOKEN_REGEX.containsMatchIn(text.substring(ri))) return ri
    return -1
}

private fun stripLeadingEpisodeMarkerIfRemainder(text: String): String {
    val m = LEADING_EPISODE_PREFIX_REGEX.matchEntire(text) ?: return text
    return m.groupValues[1].trim().ifBlank { text }
}

private fun extractVersionSuffixResult(
    cleanedText: String,
    titleHints: List<String>,
    @Suppress("UNUSED_PARAMETER") itemYear: Int?,
): TitleStripResult {
    val sortedHints = titleHints
        .asSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .sortedByDescending { it.length }
        .toList()
    for (hint in sortedHints) {
        val endIdx = matchTitlePrefixEnd(cleanedText, hint)
        if (endIdx < 0) continue
        var pos = endIdx
        val bracketYear = LEADING_BRACKET_YEAR_REGEX.find(cleanedText.substring(pos))
        if (bracketYear != null) {
            pos += bracketYear.value.length
        } else {
            val bareYear = LEADING_BARE_YEAR_REGEX.find(cleanedText.substring(pos))
            if (bareYear != null) pos += bareYear.value.length
        }
        val sepMatch = LEADING_SEP_REGEX.find(cleanedText.substring(pos))
        if (sepMatch != null) pos += sepMatch.value.length
        if (pos >= cleanedText.length) {
            return TitleStripResult(stripped = "", matchedTitle = true)
        }
        val consumedSepOrYear = pos > endIdx
        val directCjkSpec = !consumedSepOrYear && LEADING_SPEC_TOKEN_REGEX.containsMatchIn(cleanedText.substring(pos))
        if (consumedSepOrYear || directCjkSpec) {
            val rem = stripLeadingEpisodeMarkerIfRemainder(cleanedText.substring(pos).trim())
            return TitleStripResult(stripped = rem, matchedTitle = true)
        }
    }
    val canonical = EMBY_CANONICAL_YEAR_DASH_REGEX.matchEntire(cleanedText)
    if (canonical != null) {
        val rem = stripLeadingEpisodeMarkerIfRemainder(canonical.groupValues[1].trim())
        if (rem.isNotBlank()) return TitleStripResult(stripped = rem, matchedTitle = true)
    }
    return TitleStripResult(stripped = cleanedText, matchedTitle = false)
}

/**
 * 剥离版本名中与当前影片标题/年份重复的开头及常见媒体后缀，仅保留有区分度的版本规格段。
 * 若剥离后为空，回退返回清理后缀后的原名，保证不返回空串。
 */
fun stripVersionTitlePrefix(
    rawName: String,
    titleHints: List<String> = emptyList(),
    itemYear: Int? = null,
): String {
    val cleaned = stripMediaFileExtension(rawName)
    if (cleaned.isBlank()) return rawName.trim()
    val result = extractVersionSuffixResult(cleaned, titleHints, itemYear)
    return result.stripped.ifBlank { cleaned }
}

/**
 * 提取适合做文件名兜底规格解析的片段：若原名与片名（含年份/扩展名）完全一致且无版本后缀，
 * 返回 null 避免把片名里的词误判成规格标签。
 */
internal fun extractVersionMetadataHint(
    rawName: String?,
    titleHints: List<String> = emptyList(),
    itemYear: Int? = null,
): String? {
    val cleaned = rawName?.let(::stripMediaFileExtension)?.takeIf { it.isNotBlank() } ?: return null
    val result = extractVersionSuffixResult(cleaned, titleHints, itemYear)
    return if (result.matchedTitle) result.stripped.takeIf { it.isNotBlank() } else cleaned
}

/** 从文件名/版本名兜底提取分辨率（与 MediaStreams 规则统一映射为 8K / 4K / 1440p / 1080p / 720p / 576p / 480p）。 */
internal fun parseResolutionFromText(rawText: String?): String? {
    val text = rawText?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return when {
        RES_8K_REGEX.containsMatchIn(text) -> "8K"
        RES_4K_REGEX.containsMatchIn(text) -> "4K"
        RES_1440P_REGEX.containsMatchIn(text) -> "1440p"
        RES_1080P_REGEX.containsMatchIn(text) -> "1080p"
        RES_720P_REGEX.containsMatchIn(text) -> "720p"
        RES_576P_REGEX.containsMatchIn(text) -> "576p"
        RES_480P_REGEX.containsMatchIn(text) -> "480p"
        hasStandaloneUhdToken(text) -> "4K"
        else -> null
    }
}

private fun hasStandaloneUhdToken(text: String): Boolean {
    for (match in RES_UHD_REGEX.findAll(text)) {
        val prefix = text.substring(0, match.range.first)
        if (!DTS_BEFORE_UHD_REGEX.containsMatchIn(prefix)) return true
    }
    return false
}

/** 从文件名/版本名兜底提取视频编码（大写格式对齐 MediaStreams Codec）。 */
internal fun parseVideoCodecFromText(rawText: String?): String? {
    val text = rawText?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return when {
        CODEC_HEVC_REGEX.containsMatchIn(text) -> "HEVC"
        CODEC_AV1_REGEX.containsMatchIn(text) -> "AV1"
        CODEC_H264_REGEX.containsMatchIn(text) -> "H264"
        CODEC_VP9_REGEX.containsMatchIn(text) -> "VP9"
        CODEC_VC1_REGEX.containsMatchIn(text) -> "VC1"
        CODEC_MPEG2_REGEX.containsMatchIn(text) -> "MPEG2"
        else -> null
    }
}

private fun parseAdjacentChannel(text: String, range: IntRange): Pair<String?, Int?> {
    val after = text.substring((range.last + 1).coerceAtMost(text.length))
    val layout = TRAILING_CHANNEL_REGEX.find(after)?.groupValues?.getOrNull(1)
        ?: run {
            val beforeStart = (range.first - 16).coerceAtLeast(0)
            val before = text.substring(beforeStart, range.first)
            LEADING_CHANNEL_REGEX.find(before)?.groupValues?.getOrNull(1)
        }
    val ch = when (layout) {
        "7.2", "7.1" -> 8
        "5.1" -> 6
        "2.0" -> 2
        "1.0" -> 1
        else -> null
    }
    return layout to ch
}

private val TRAILING_ATMOS_REGEX =
    Regex("""(?i)^(?:[.\-_\s/+]*(?:7\.2|7\.1|5\.1|2\.0|1\.0)(?:ch)?|[.\-_\s/+]*(?:Dolby|Plus|Core|Surround|Audio)){0,3}[.\-_\s/+]*(?:ATMOS|JOC)(?![A-Z0-9])""")

private val LEADING_ATMOS_REGEX =
    Regex("""(?i)(?<![A-Z0-9])(?:ATMOS|JOC)(?:[.\-_\s/+]*(?:7\.2|7\.1|5\.1|2\.0|1\.0)(?:ch)?|[.\-_\s/+]*(?:Dolby|Plus|Core|Surround|Audio)){0,3}[.\-_\s/+]*$""")

private fun hasAtmosNear(text: String, range: IntRange): Boolean {
    val after = text.substring((range.last + 1).coerceAtMost(text.length))
    if (TRAILING_ATMOS_REGEX.containsMatchIn(after)) return true
    val beforeStart = (range.first - 24).coerceAtLeast(0)
    val before = text.substring(beforeStart, range.first)
    return LEADING_ATMOS_REGEX.containsMatchIn(before)
}

/** 从文件名/版本名兜底提取最高优先级音频规格（仅匹配明确编码，声道严格就近绑定防误判片名版本号）。 */
internal fun parseAudioFromText(rawText: String?): ParsedFilenameAudio? {
    val text = rawText?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val hasAtmosAnywhere = AUDIO_ATMOS_TOKEN_REGEX.containsMatchIn(text)
    val trueHdMatch = AUDIO_TRUEHD_REGEX.find(text)
    val ddpaMatch = AUDIO_DDPA_REGEX.find(text)
    val ddpMatch = AUDIO_DDP_REGEX.find(text)

    val candidates = mutableListOf<ParsedFilenameAudio>()
    fun addCandidate(codec: String, badgeCodec: String, rank: Int, range: IntRange) {
        val (layout, ch) = parseAdjacentChannel(text, range)
        candidates += ParsedFilenameAudio(
            codec = codec,
            badgeCodec = badgeCodec,
            channelLayout = layout,
            channels = ch,
            rank = rank * 100 + (ch ?: 0),
        )
    }

    if (trueHdMatch != null) {
        val isAtmos = hasAtmosNear(text, trueHdMatch.range) ||
            (hasAtmosAnywhere && ddpaMatch == null && ddpMatch == null)
        addCandidate(
            codec = if (isAtmos) "TrueHD Atmos" else "TrueHD",
            badgeCodec = "TrueHD",
            rank = if (isAtmos) 90 else 85,
            range = trueHdMatch.range,
        )
    }
    AUDIO_DTS_X_REGEX.find(text)?.let { addCandidate("DTS:X", "DTS:X", 84, it.range) }
    AUDIO_DTS_HD_MA_REGEX.find(text)?.let { addCandidate("DTS-HD MA", "DTS-HD", 80, it.range) }
    AUDIO_DTS_HD_HRA_REGEX.find(text)?.let { addCandidate("DTS-HD HRA", "DTS-HD", 78, it.range) }
    AUDIO_DTS_HD_REGEX.find(text)?.let { addCandidate("DTS-HD", "DTS-HD", 78, it.range) }
    AUDIO_FLAC_REGEX.find(text)?.let { addCandidate("FLAC", "FLAC", 75, it.range) }
    AUDIO_PCM_REGEX.find(text)?.let { addCandidate("PCM", "PCM", 74, it.range) }
    if (ddpaMatch != null) {
        addCandidate("DD+ Atmos", "DD+", 68, ddpaMatch.range)
    } else if (ddpMatch != null) {
        val isAtmos = hasAtmosNear(text, ddpMatch.range) || (hasAtmosAnywhere && trueHdMatch == null)
        addCandidate(
            codec = if (isAtmos) "DD+ Atmos" else "DD+",
            badgeCodec = "DD+",
            rank = if (isAtmos) 68 else 60,
            range = ddpMatch.range,
        )
    }
    AUDIO_DTS_REGEX.find(text)?.let { addCandidate("DTS", "DTS", 65, it.range) }
    if (trueHdMatch == null && ddpaMatch == null && ddpMatch == null) {
        AUDIO_ATMOS_STANDALONE_REGEX.find(text)?.let { addCandidate("Atmos", "Atmos", 55, it.range) }
    }
    AUDIO_DD_REGEX.find(text)?.let { addCandidate("DD", "DD", 50, it.range) }
    AUDIO_OPUS_REGEX.find(text)?.let { addCandidate("Opus", "Opus", 45, it.range) }
    AUDIO_AAC_REGEX.find(text)?.let { addCandidate("AAC", "AAC", 40, it.range) }

    return candidates.maxByOrNull { it.rank }
}

internal fun pickBestParsedAudio(
    primary: ParsedFilenameAudio?,
    secondary: ParsedFilenameAudio?,
): ParsedFilenameAudio? = when {
    primary == null -> secondary
    secondary == null -> primary
    secondary.rank > primary.rank -> secondary
    else -> primary
}
