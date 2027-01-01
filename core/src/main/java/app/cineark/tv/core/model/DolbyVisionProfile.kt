package app.cineark.tv.core.model

/** 杜比视界 Profile 的电视盒子兼容性风险分级（仅用于视觉提示，不改变自动选流规则）。 */
enum class DvProfileRisk {
    /** P7 / P7.* 蓝光双层（FEL/MEL），部分电视盒子硬解易报错。 */
    WARN,

    /** P5 / P5.* 单层无 HDR10 兼容层，非 DV 设备易偏绿紫。 */
    INFO,

    /** P8.1 / P8 / P4 等主流兼容配置。 */
    SAFE,

    /** 非杜比视界或无法识别 Profile。 */
    NONE,
}

private val DV_PROFILE_NORMALIZE_REGEX =
    Regex("""^(?:PROFILE[\s._-]*|P)?0*(\d{1,2})(?:\.0*(\d))?$""", RegexOption.IGNORE_CASE)

private val DV_EMBY_SUBTYPE_REGEX =
    Regex("""(?i)(?<![A-Z0-9])DoviProfile(\d{1,3})(?:\.(\d))?(?![A-Z0-9])""")

private val DV_CODEC_PROFILE_REGEX =
    Regex("""(?<![A-Z0-9])(?:dvhe|dvh1|dvav|dva1|dav1)\.(\d{1,2})(?:\.\d{1,2})?(?![A-Z0-9])""", RegexOption.IGNORE_CASE)

private val DV_TEXT_CONTEXT_REGEX =
    Regex("""(?i)(?:DOVI|DOLBY[\s._-]*VISION|(?<![A-Z0-9])DV(?![A-Z0-9]))""")

private val DV_TEXT_PROFILE_KEYWORD_REGEX =
    Regex("""(?i)(?<![A-Z0-9])Profile[\s._-]*0*([1-9]\d?(?:\.\d)?)(?![A-Z0-9])""")

private val DV_TEXT_SHORT_PROFILE_REGEX =
    Regex("""(?i)(?:DOVI|DOLBY[\s._-]*VISION|(?<![A-Z0-9])DV(?![A-Z0-9]))[^\r\n]{0,48}?(?<![A-Z0-9])P0?([45789]|10)(?:\.0?([01246])(?![A-Z0-9])|(?!\.\d)(?![A-Z0-9]))""")

private val DV_TEXT_REVERSE_SHORT_PROFILE_REGEX =
    Regex("""(?i)(?<![A-Z0-9])P0?([45789]|10)(?:\.0?([01246])(?![A-Z0-9])|(?!\.\d)(?![A-Z0-9]))(?:[\s._/-]+(?:FEL|MEL|BL|RPU|HDR10\+?|HDR|HEVC)){0,2}[\s._/-]+(?:DOVI|DOLBY[\s._-]*VISION|(?<![A-Z0-9])DV(?![A-Z0-9]))""")

private val DV_TEXT_COMPACT_PROFILE_REGEX =
    Regex("""(?i)(?<![A-Z0-9])(?:DOVI|DV)0?(?:(4)(?:\.(2))?|(5)(?:\.(0))?|(7)(?:\.([06]))?|(8)(?:\.([0124]))?|(9)(?:\.([02]))?|(10)(?:\.([0124]))?)(?!\.\d)(?![A-Z0-9])""")

/** 匹配带分隔符且无 P/Profile 前缀的非声道小数版本号（如 DV 8.1 / DV.8.1 / Dolby Vision 8.1 / DoVi 7.6），避开 5.1/7.1 声道。 */
private val DV_TEXT_SEPARATED_DOTTED_PROFILE_REGEX =
    Regex("""(?i)(?:DOVI|DOLBY[\s._-]*VISION|(?<![A-Z0-9])DV(?![A-Z0-9]))[\s._/-]+0?(?:(4)\.(2)|(7)\.(6)|(8)\.([124])|(9)\.(2)|(10)\.([124]))(?!\.\d)(?![A-Z0-9])""")

private val DV_RANGE_TOKEN_REGEX =
    Regex("""(?i)(?:DOVI|DOLBY|\bDV\b)""")

/** 规范化杜比视界 Profile（如 "P07.06" -> "7.6"、"5.0" -> "5"、"Profile 8.1" -> "8.1"）。 */
fun normalizeDvProfile(raw: String?): String? {
    val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val match = DV_PROFILE_NORMALIZE_REGEX.matchEntire(trimmed) ?: return null
    val major = match.groupValues[1].toIntOrNull()?.takeIf { it in 1..20 } ?: return null
    val minorRaw = match.groupValues[2]
    if (minorRaw.isEmpty()) return major.toString()
    val minor = minorRaw.toIntOrNull()?.takeIf { it in 0..9 } ?: return null
    return if (minor == 0) major.toString() else "$major.$minor"
}

/** 根据规范化 Profile 返回视觉风险语义等级。 */
fun classifyDvProfileRisk(dvProfile: String?): DvProfileRisk {
    val norm = normalizeDvProfile(dvProfile) ?: return DvProfileRisk.NONE
    val major = norm.substringBefore('.').toIntOrNull() ?: return DvProfileRisk.NONE
    return when (major) {
        7 -> DvProfileRisk.WARN
        5 -> DvProfileRisk.INFO
        else -> DvProfileRisk.SAFE
    }
}

/** 判断动态范围文案是否表示杜比视界。 */
fun isDolbyVisionRange(videoRange: String?): Boolean {
    val trimmed = videoRange?.trim()?.takeIf { it.isNotEmpty() } ?: return false
    return DV_RANGE_TOKEN_REGEX.containsMatchIn(trimmed)
}

/** 格式化紧凑动态范围标签：存在有效 Profile 时输出 "DV P7.6" / "DV P8.1" / "DV P5"；无 Profile 的杜比视界统一简写为 "DV"；其余回退原始 videoRange。 */
fun formatDynamicRangeLabel(videoRange: String?, dvProfile: String?): String? {
    val norm = normalizeDvProfile(dvProfile)
    if (norm != null) return "DV P$norm"
    val trimmed = videoRange?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return if (isDolbyVisionRange(trimmed)) "DV" else trimmed
}

/** 格式化全屏媒体信息页的完整动态范围说明（无 Profile 且含基础层时明确标注兼容层）。 */
fun formatDetailedDynamicRangeLabel(videoRange: String?, dvProfile: String?): String? {
    val norm = normalizeDvProfile(dvProfile)
    if (norm != null) return "Dolby Vision P$norm"
    val trimmed = videoRange?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return when (trimmed.uppercase()) {
        "DV+HDR10" -> "DV (HDR10 兼容)"
        "DV+HLG" -> "DV (HLG 兼容)"
        "DV" -> "Dolby Vision"
        else -> trimmed
    }
}

/**
 * 从编解码器字符串（如 `dvhe.07.06`、`dvh1.08.09`）提取杜比视界主 Profile。
 * 注意：codecs 第 3 段是 Level（并非 BL Signal Compatibility ID），绝不能拼成 P8.9！
 */
fun extractDvProfileFromCodecs(codecs: String?): String? {
    val text = codecs?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val match = DV_CODEC_PROFILE_REGEX.find(text) ?: return null
    return normalizeDvProfile(match.groupValues[1])
}

/**
 * 解析 Emby `ExtendedVideoSubType` 枚举（如 `DoviProfile76` -> `"7.6"`、`DoviProfile81` -> `"8.1"`、
 * `DoviProfile50` -> `"5"`、`DoviProfile101` -> `"10.1"`、`DoviProfile7` -> `"7"`）。
 */
fun parseEmbyDvSubType(raw: String?): String? {
    val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val match = DV_EMBY_SUBTYPE_REGEX.find(text) ?: return null
    val digits = match.groupValues[1]
    val dottedMinor = match.groupValues[2]
    val candidate = when {
        dottedMinor.isNotEmpty() -> "$digits.$dottedMinor"
        digits.length == 1 -> digits
        digits.length in 2..3 -> "${digits.dropLast(1)}.${digits.last()}"
        else -> return null
    }
    return normalizeDvProfile(candidate)
}

/** 从 VideoDoViTitle / ExtendedVideoSubTypeDescription / DisplayTitle / Title / CodecTag / 文件名中兜底解析杜比视界 Profile。 */
fun parseDvProfileFromText(
    rawText: String?,
    assumeDolbyVisionContext: Boolean = false,
): String? {
    val text = rawText?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    parseEmbyDvSubType(text)?.let { return it }
    if (assumeDolbyVisionContext || DV_TEXT_CONTEXT_REGEX.containsMatchIn(text)) {
        DV_TEXT_PROFILE_KEYWORD_REGEX.find(text)?.let { match ->
            normalizeDvProfile(match.groupValues[1])?.let { return it }
        }
    }
    DV_TEXT_SHORT_PROFILE_REGEX.find(text)?.let { match ->
        val major = match.groupValues[1]
        val minor = match.groupValues[2]
        val combined = if (minor.isNotEmpty()) "$major.$minor" else major
        normalizeDvProfile(combined)?.let { return it }
    }
    DV_TEXT_REVERSE_SHORT_PROFILE_REGEX.find(text)?.let { match ->
        val major = match.groupValues[1]
        val minor = match.groupValues[2]
        val combined = if (minor.isNotEmpty()) "$major.$minor" else major
        normalizeDvProfile(combined)?.let { return it }
    }
    DV_TEXT_COMPACT_PROFILE_REGEX.find(text)?.let { match ->
        for (idx in 1..11 step 2) {
            val major = match.groupValues[idx]
            if (major.isNotEmpty()) {
                val minor = match.groupValues[idx + 1]
                val combined = if (minor.isNotEmpty()) "$major.$minor" else major
                normalizeDvProfile(combined)?.let { return it }
            }
        }
    }
    DV_TEXT_SEPARATED_DOTTED_PROFILE_REGEX.find(text)?.let { match ->
        for (idx in 1..9 step 2) {
            val major = match.groupValues[idx]
            if (major.isNotEmpty()) {
                val minor = match.groupValues[idx + 1]
                normalizeDvProfile("$major.$minor")?.let { return it }
            }
        }
    }
    return extractDvProfileFromCodecs(text)
}
