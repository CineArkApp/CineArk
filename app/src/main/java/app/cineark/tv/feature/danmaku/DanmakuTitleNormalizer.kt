package app.cineark.tv.feature.danmaku

internal object DanmakuTitleNormalizer {
    private val CUSTOM_API_SUFFIXES = listOf(
        "/api/v2/search/episodes",
        "/api/v2/search/anime",
        "/api/v2/match",
        "/api/v2",
        "/api/v3/search/animetitle",
        "/api/v3/danmuinfo",
        "/api/v3",
    )
    private const val PLATFORM_TOKEN_PATTERN =
        "(?:tencent|qqvideo|qq|bilibili|bili|b站|iqiyi|qiyi|爱奇艺|youku|优酷|mgtv|mango|芒果(?:tv)?|腾讯(?:视频)?|acfun|a站|dandanplay|dandan|弹弹play|bahamut|巴哈姆特|巴哈|netflix|disney\\+?)"
    private val PLATFORM_FROM_TAIL_REGEX = Regex("""\s+from\s+$PLATFORM_TOKEN_PATTERN\s*$""", RegexOption.IGNORE_CASE)
    private val PLATFORM_BRACKET_HEAD_REGEX = Regex(
        """^\s*(?:\[$PLATFORM_TOKEN_PATTERN\]|【$PLATFORM_TOKEN_PATTERN】|\($PLATFORM_TOKEN_PATTERN\)|（$PLATFORM_TOKEN_PATTERN）)\s*""",
        RegexOption.IGNORE_CASE,
    )
    private val PLATFORM_BRACKET_TAIL_REGEX = Regex(
        """\s*(?:\[$PLATFORM_TOKEN_PATTERN\]|【$PLATFORM_TOKEN_PATTERN】|\($PLATFORM_TOKEN_PATTERN\)|（$PLATFORM_TOKEN_PATTERN）)\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val PLATFORM_DASH_TAIL_REGEX = Regex("""\s*[-—–]\s*$PLATFORM_TOKEN_PATTERN\s*$""", RegexOption.IGNORE_CASE)

    internal val YEAR_PAREN_REGEX = Regex("""\s*[(\[（【](?:19|20)\d{2}[)\]）】]\s*""")
    private val YEAR_EXTRACT_PAREN_REGEX = Regex("""[(\[（【]((?:19|20)\d{2})[)\]）】]""")
    private val YEAR_EXTRACT_TRAILING_REGEX = Regex("""(?<=\s)((?:19|20)\d{2})\s*$""")
    private val SEASON_SUFFIX_REGEX = Regex(
        """\s*(?:第\s*[一二三四五六七八九十百零两\d]+\s*[季部]|Season\s*\d+|\d+(?:st|nd|rd|th)\s+Season|S\d{1,2})\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val SEASON_CN_REGEX = Regex("""第\s*([一二三四五六七八九十百零两\d]+)\s*[季部]""")
    private val SEASON_EN_REGEX = Regex("""(?<![a-zA-Z])Season\s*0*(\d{1,2})(?!\d)""", RegexOption.IGNORE_CASE)
    private val SEASON_ORD_REGEX = Regex("""(?<![a-zA-Z])0*(\d{1,2})(?:st|nd|rd|th)\s+Season(?![a-zA-Z])""", RegexOption.IGNORE_CASE)
    private val SEASON_S_REGEX = Regex("""(?<![a-zA-Z0-9])S0*(\d{1,2})(?!\d)(?=\s*E\d+|[^a-zA-Z]|$)""", RegexOption.IGNORE_CASE)
    internal val FINAL_SEASON_REGEX = Regex("""最终季|最終季|完结篇|完結篇|(?<![a-zA-Z])Final\s+Season(?![a-zA-Z])""", RegexOption.IGNORE_CASE)
    internal val TRAILING_ROMAN_SEASON_REGEX = Regex("""^[\s:：·•\-—]*(II|III|IV|V|VI|Ⅱ|Ⅲ|Ⅳ|Ⅴ|Ⅵ)$""", RegexOption.IGNORE_CASE)
    internal val TRAILING_ARABIC_SEASON_REGEX = Regex("""^[\s:：·•\-—]*0*([2-9]|1\d|20)$""")
    internal val TITLE_NOISE_REGEX = Regex("""[\s:：·•\-—_.,，。!！?？()（）\[\]【】]+""")
    private val PROMO_EXTRA_EN_REGEX = Regex(
        """(?<![a-zA-Z0-9])(?:PV\d*|CM\d*|OP\d*|ED\d*|NCOP\d*|NCED\d*|TRAILER\d*|TEASER\d*)(?![a-zA-Z])|(?<![a-zA-Z])(?:BD|DVD|DISC)[\s._-]*MENU(?![a-zA-Z])|^[\s\[\(【（]*(?:MENU|PREVIEW)\d*[\s\]\)】）]*$""",
        RegexOption.IGNORE_CASE,
    )
    private val PROMO_EXTRA_CN_REGEX = Regex(
        """预告片|預告片|花絮|片花|宣传片|宣傳片|先导|先導|总集篇|總集篇|精华版|精華版|幕后花絮|幕後花絮|幕后制作|幕後製作|片尾彩蛋|主创访谈|主創訪談|(?:^|[\s\[\(【（\-—·:：])(?:预告|預告|幕后|幕後|彩蛋|访谈|訪談)(?:$|[\s\]\)】）\-—·:：\d])""",
    )
    private val SPECIAL_EP_EN_REGEX = Regex(
        """(?<![a-zA-Z0-9])(?:SP\d*|OVA\d*|OAD\d*|S00\s*E\d+)(?![a-zA-Z])|[\[\(【（]\s*(?:BONUS|SPECIAL|EXTRA|PREVIEW)\s*\d*\s*[\]\)】）]|^\s*(?:BONUS|SPECIAL|EXTRA|PREVIEW)(?:\s*#?\d+|\s*$)""",
        RegexOption.IGNORE_CASE,
    )
    private val SPECIAL_EP_CN_REGEX = Regex("""特别篇|特別篇|番外|特辑|特輯|特典|小剧场|小劇場""")
    private val FRACTIONAL_EP_REGEX = Regex(
        """(?:第\s*\d+\.\d+\s*[集话話期回幕]|(?<![a-zA-Z])(?:S\d{1,2}\s*E|EP|Episode|E)[\s._-]*\d+\.\d+|^\s*#?\s*\d+\.\d+(?=\s|$|[-–—.:：]))""",
        RegexOption.IGNORE_CASE,
    )
    private val EP_SE_REGEX = Regex("""(?<![a-zA-Z])S\d{1,2}\s*E0*(\d{1,4})(?!\.\d)(?!\d)""", RegexOption.IGNORE_CASE)
    private val EP_CN_NUM_REGEX = Regex("""第\s*0*(\d{1,4})\s*[集话話期回幕]""")
    private val EP_BARE_CN_UNIT_REGEX = Regex("""(?<![\d.全共总總])0*(\d{1,4})\s*[集话話期回幕](?!\d)""")
    private val EP_CN_CHAR_REGEX = Regex("""第\s*([一二三四五六七八九十百零两]+)\s*[集话話期回幕]""")
    private val EP_EN_PREFIX_REGEX = Regex("""(?<![a-zA-Z])(?:EP|Episode)[\s._-]*0*(\d{1,4})(?!\.\d)(?!\d)""", RegexOption.IGNORE_CASE)
    private val EP_SHORT_E_REGEX = Regex("""(?<![a-zA-Z0-9])E0*(\d{1,4})(?!\.\d)(?![\da-zA-Z])""", RegexOption.IGNORE_CASE)
    private val EP_HASH_REGEX = Regex("""#0*(\d{1,4})(?!\.\d)(?!\d)""")
    private val EP_LEADING_NUM_REGEX = Regex("""^\s*0*(\d{1,4})(?!\.\d)(?![\d季部年月日pPkK%％万亿倍岁])(?:\s|$|[-–—_.:：、)）\]】])""")
    private val SPECIAL_EP_NUM_REGEX = Regex(
        """(?:(?<![a-zA-Z])(?:SP|OVA|OAD|Special)|特别篇|特別篇|番外|特典)[\s#._-]*第?\s*0*(\d{1,3})(?!\.\d)(?!\d)""",
        RegexOption.IGNORE_CASE,
    )
    private val GENERIC_SEASON_NAME_REGEX = Regex(
        """^(?:第\s*[一二三四五六七八九十百零两\d]+\s*[季部]|Season\s*0*\d+|\d+(?:st|nd|rd|th)\s+Season|S0*\d+|Specials?|特别篇|特別篇|番外篇?|特典|剧场版|正片|未知季?)$""",
        RegexOption.IGNORE_CASE,
    )
    private val LEADING_SEASON_PREFIX_REGEX = Regex(
        """^(?:第\s*[一二三四五六七八九十百零两\d]+\s*[季部]|Season\s*0*\d+|\d+(?:st|nd|rd|th)\s+Season|S0*\d+)[\s:：·•\-—/]+""",
        RegexOption.IGNORE_CASE,
    )

    internal fun normalizeTitleForCompare(raw: String): String =
        cleanSearchKeyword(raw).lowercase().replace(TITLE_NOISE_REGEX, "")

    internal fun extractSeasonSubtitle(baseTitle: String, seasonName: String?): String? {
        val raw = seasonName?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val strippedPrefix = LEADING_SEASON_PREFIX_REGEX.replace(raw, "").trim()
        if (strippedPrefix.isEmpty() || GENERIC_SEASON_NAME_REGEX.matches(strippedPrefix)) return null
        val cleanBase = cleanSearchKeyword(baseTitle)
        val nb = cleanBase.lowercase().replace(TITLE_NOISE_REGEX, "")
        val ns = strippedPrefix.lowercase().replace(TITLE_NOISE_REGEX, "")
        if (ns.isEmpty() || (nb.isNotEmpty() && ns == nb)) return null
        if (cleanBase.isNotEmpty() && strippedPrefix.startsWith(cleanBase, ignoreCase = true)) {
            val tail = strippedPrefix.substring(cleanBase.length)
                .trimStart(' ', ':', '：', '-', '—', '·', '•', '/', '　')
            if (tail.isEmpty() || GENERIC_SEASON_NAME_REGEX.matches(tail)) return null
            return tail
        }
        return strippedPrefix
    }

    private fun chineseSeasonNum(n: Int): String? = when (n) {
        1 -> "一"; 2 -> "二"; 3 -> "三"; 4 -> "四"; 5 -> "五"
        6 -> "六"; 7 -> "七"; 8 -> "八"; 9 -> "九"; 10 -> "十"
        else -> null
    }

    internal fun parseChineseNumber(raw: String): Int? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        s.toIntOrNull()?.let { return it }
        var total = 0
        var current = 0
        for (ch in s) {
            val digit = when (ch) {
                '零', '〇' -> 0; '一' -> 1; '二', '两', '兩' -> 2; '三' -> 3; '四' -> 4
                '五' -> 5; '六' -> 6; '七' -> 7; '八' -> 8; '九' -> 9
                else -> -1
            }
            if (digit >= 0) {
                current = digit
            } else {
                val unit = when (ch) { '十' -> 10; '百' -> 100; else -> return null }
                total += (if (current == 0) 1 else current) * unit
                current = 0
            }
        }
        val result = total + current
        return if (result > 0) result else null
    }

    internal fun buildSeasonQueryVariants(rawKeyword: String, seasonNumber: Int?, seasonName: String? = null): List<String> {
        val rawKw = rawKeyword.trim()
        if (rawKw.isEmpty()) return emptyList()
        val cleaned = cleanSearchKeyword(rawKw)
        val hasSeasonInRaw = SEASON_SUFFIX_REGEX.containsMatchIn(rawKw)
        val subtitle = extractSeasonSubtitle(cleaned, seasonName)
        return buildList {
            if (!subtitle.isNullOrBlank() && cleaned.isNotBlank()) {
                add("$cleaned $subtitle")
                val splitFirst = subtitle.split('/', '／').firstOrNull()?.trim()
                if (!splitFirst.isNullOrBlank() && splitFirst != subtitle && splitFirst.length >= 2) add("$cleaned $splitFirst")
            }
            if (seasonNumber != null && seasonNumber > 1 && !hasSeasonInRaw && cleaned.isNotBlank()) {
                chineseSeasonNum(seasonNumber)?.let { add("${cleaned}第${it}季") }
                add("$cleaned 第${seasonNumber}季")
                add("$cleaned Season $seasonNumber")
            }
            add(rawKw)
            if (cleaned.isNotBlank() && cleaned != rawKw) add(cleaned)
        }.distinct()
    }

    internal fun buildOnlineQueryPlan(
        keyword: String,
        originalTitle: String? = null,
        seasonNumber: Int? = null,
        seasonName: String? = null,
    ): List<String> {
        val primary = buildSeasonQueryVariants(keyword, seasonNumber, seasonName)
        val orig = originalTitle?.trim().orEmpty()
        if (orig.isEmpty() || normalizeTitleForCompare(orig) == normalizeTitleForCompare(keyword)) return primary
        val origSeasonName = seasonName?.takeIf { sn -> sn.all { it.code < 128 } || orig.any { it.code in 0x4E00..0x9FFF } }
        val fallback = buildSeasonQueryVariants(orig, seasonNumber, origSeasonName)
        return (primary + fallback).distinct()
    }

    internal fun normalizeCustomApiRoot(raw: String): String {
        var s = raw.trim().trimEnd('/')
        if (s.isEmpty()) return s
        val lower = s.lowercase()
        for (suffix in CUSTOM_API_SUFFIXES) {
            if (lower.endsWith(suffix)) {
                s = s.substring(0, s.length - suffix.length).trimEnd('/')
                break
            }
        }
        return s
    }

    internal fun stripPlatformSourceTags(title: String): String {
        var s = title.trim()
        if (s.isEmpty()) return s
        repeat(4) {
            val prev = s
            s = PLATFORM_FROM_TAIL_REGEX.replace(s, "")
            s = PLATFORM_BRACKET_HEAD_REGEX.replace(s, "")
            s = PLATFORM_BRACKET_TAIL_REGEX.replace(s, "")
            s = PLATFORM_DASH_TAIL_REGEX.replace(s, "")
            s = s.trim()
            if (s == prev) return s
        }
        return s
    }

    internal fun cleanSearchKeyword(raw: String): String =
        SEASON_SUFFIX_REGEX.replace(YEAR_PAREN_REGEX.replace(raw.trim(), " "), "").trim()

    internal fun extractYear(title: String): Int? {
        YEAR_EXTRACT_PAREN_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        val trailing = YEAR_EXTRACT_TRAILING_REGEX.find(title)
        if (trailing != null && title.substring(0, trailing.range.first).isNotBlank()) {
            return trailing.groupValues[1].toIntOrNull()
        }
        return null
    }

    internal fun extractSeasonNumber(title: String, baseTitleHint: String? = null): Int? {
        SEASON_CN_REGEX.find(title)?.groupValues?.getOrNull(1)?.let(::parseChineseNumber)?.takeIf { it in 1..50 }?.let { return it }
        SEASON_EN_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..50 }?.let { return it }
        SEASON_ORD_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..50 }?.let { return it }
        SEASON_S_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 0..50 }?.let { return it }
        if (!baseTitleHint.isNullOrBlank()) {
            val strippedTitle = stripPlatformSourceTags(title).ifBlank { title }
            val cleanCand = YEAR_PAREN_REGEX.replace(strippedTitle.trim(), " ").trim()
            val cleanBase = cleanSearchKeyword(baseTitleHint)
            if (cleanBase.isNotEmpty() && cleanCand.length > cleanBase.length && cleanCand.startsWith(cleanBase, ignoreCase = true)) {
                val tail = cleanCand.substring(cleanBase.length)
                TRAILING_ROMAN_SEASON_REGEX.find(tail)?.groupValues?.getOrNull(1)?.uppercase()?.let { roman ->
                    return when (roman) {
                        "II", "Ⅱ" -> 2; "III", "Ⅲ" -> 3; "IV", "Ⅳ" -> 4; "V", "Ⅴ" -> 5; "VI", "Ⅵ" -> 6
                        else -> null
                    }
                }
                TRAILING_ARABIC_SEASON_REGEX.find(tail)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
            }
        }
        return null
    }

    internal fun isPromoExtraEpisode(title: String): Boolean =
        title.isNotBlank() && (PROMO_EXTRA_EN_REGEX.containsMatchIn(title) || PROMO_EXTRA_CN_REGEX.containsMatchIn(title))

    internal fun isSpecialOrExtraEpisode(title: String): Boolean =
        title.isNotBlank() && (
            isPromoExtraEpisode(title) ||
                SPECIAL_EP_EN_REGEX.containsMatchIn(title) ||
                SPECIAL_EP_CN_REGEX.containsMatchIn(title) ||
                FRACTIONAL_EP_REGEX.containsMatchIn(title)
            )

    internal fun extractExplicitEpisodeNumber(title: String): Int? {
        if (title.isBlank() || FRACTIONAL_EP_REGEX.containsMatchIn(title)) return null
        EP_SE_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        EP_CN_NUM_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        EP_BARE_CN_UNIT_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        EP_EN_PREFIX_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        EP_SHORT_E_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        EP_HASH_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        EP_CN_CHAR_REGEX.find(title)?.groupValues?.getOrNull(1)?.let(::parseChineseNumber)?.let { return it }
        return null
    }

    internal fun extractEpisodeNumber(title: String): Int? {
        extractExplicitEpisodeNumber(title)?.let { return it }
        if (title.isBlank() || FRACTIONAL_EP_REGEX.containsMatchIn(title)) return null
        EP_LEADING_NUM_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { n ->
            if (n !in 1900..2099) return n
        }
        return null
    }

    internal fun extractSpecialEpisodeNumber(title: String): Int? {
        if (title.isBlank() || FRACTIONAL_EP_REGEX.containsMatchIn(title)) return null
        SPECIAL_EP_NUM_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        return extractEpisodeNumber(title)
    }
}
