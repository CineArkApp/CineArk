package app.cineark.tv.feature.danmaku

import java.io.File
import java.net.URI

internal object DanmakuTitleMatcher {
    internal const val MIN_ANIME_MATCH_SCORE = 25
    private const val MAX_V2_COMMENT_CANDIDATES = 4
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
    private val PLATFORM_FROM_TAIL_REGEX = Regex(
        """\s+from\s+$PLATFORM_TOKEN_PATTERN\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val PLATFORM_BRACKET_HEAD_REGEX = Regex(
        """^\s*(?:\[$PLATFORM_TOKEN_PATTERN\]|【$PLATFORM_TOKEN_PATTERN】|\($PLATFORM_TOKEN_PATTERN\)|（$PLATFORM_TOKEN_PATTERN）)\s*""",
        RegexOption.IGNORE_CASE,
    )
    private val PLATFORM_BRACKET_TAIL_REGEX = Regex(
        """\s*(?:\[$PLATFORM_TOKEN_PATTERN\]|【$PLATFORM_TOKEN_PATTERN】|\($PLATFORM_TOKEN_PATTERN\)|（$PLATFORM_TOKEN_PATTERN）)\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val PLATFORM_DASH_TAIL_REGEX = Regex(
        """\s*[-—–]\s*$PLATFORM_TOKEN_PATTERN\s*$""",
        RegexOption.IGNORE_CASE,
    )

    private val INVALID_FILE_CHARS = Regex("""[\\/:*?"<>|]""")
    private val YEAR_PAREN_REGEX = Regex("""\s*[(\[（【](?:19|20)\d{2}[)\]）】]\s*""")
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
    private val FINAL_SEASON_REGEX = Regex("""最终季|最終季|完结篇|完結篇|(?<![a-zA-Z])Final\s+Season(?![a-zA-Z])""", RegexOption.IGNORE_CASE)
    private val TRAILING_ROMAN_SEASON_REGEX = Regex("""^[\s:：·•\-—]*(II|III|IV|V|VI|Ⅱ|Ⅲ|Ⅳ|Ⅴ|Ⅵ)$""", RegexOption.IGNORE_CASE)
    private val TRAILING_ARABIC_SEASON_REGEX = Regex("""^[\s:：·•\-—]*0*([2-9]|1\d|20)$""")
    private val TITLE_NOISE_REGEX = Regex("""[\s:：·•\-—_.,，。!！?？()（）\[\]【】]+""")
    private val VARIANT_PENALTY_TOKENS = listOf("中配", "粤配", "英配", "预告", "花絮", "特辑", "PV", "CM", "总集篇", "reaction")
    internal val SPINOFF_PENALTY_TOKENS = listOf(
        "剧场版", "劇場版", "电影版", "電影版", "OVA", "OAD", "番外", "特别篇", "特別篇",
        "真人版", "动态漫", "動態漫", "小剧场", "小劇場", "迷你剧场",
    )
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
    private val SPECIAL_EP_CN_REGEX = Regex(
        """特别篇|特別篇|番外|特辑|特輯|特典|小剧场|小劇場""",
    )
    private val LOCAL_LEADING_GROUP_REGEX = Regex("""^(?:(?:\[[^\]]*\]|【[^】]*】|\([^)]*\))[\s._-]*)+""")
    private val LOCAL_LEADING_YEAR_REGEX = Regex("""^(?:[(\[（【](?:19|20)\d{2}[)\]）】]|(?:19|20)\d{2})[\s._\-:：·]*""")
    private val LOCAL_LEADING_SEASON_REGEX = Regex(
        """^(?:第\s*[一二三四五六七八九十百零两\d]+\s*[季部]|season\s*0*\d+(?!\d)|\d+(?:st|nd|rd|th)\s+season|s0*\d+(?!\d|\s*e\d+))[\s._\-:：·]*""",
        RegexOption.IGNORE_CASE,
    )
    private val LOCAL_DIRECT_MARKER_REGEX = Regex(
        """^(?:第\s*[一二三四五六七八九十百零两\d]+\s*[季部集话話期回幕]|season\s*0*\d+|\d+(?:st|nd|rd|th)\s+season|s0*\d+(?:\s*e0*\d+)?|(?:ep|episode)[\s._-]*0*\d+|e0*\d+(?![\da-z])|#0*\d+|(?:sp|ova|oad|special)\s*#?\d*|特别篇|特別篇|番外|特典)""",
        RegexOption.IGNORE_CASE,
    )
    private val LOCAL_VALID_EP_START_REGEX = Regex(
        """^(?:s\d{1,2}\s*e0*\d+|第\s*(?:0*\d+|[一二三四五六七八九十百零两]+)\s*[集话話期回幕]|(?:ep|episode)[\s._-]*0*\d+|e0*\d+(?![\da-z])|#0*\d+|\d{1,4}(?:$|[\s.\-\[\(【（])|(?:sp|ova|oad|special)\s*#?\d*|特别篇|特別篇|番外|特典)""",
        RegexOption.IGNORE_CASE,
    )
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
    private val LOCAL_TAIL_EP_REGEX = Regex("""^[\s._-]+0*(\d{1,4})$""")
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

    /**
     * 从服务端 `SeasonName` 中提取有区分度的季副标题（如「游郭篇」「最终季」「Alicization」）。
     * 若仅是通用季名（如「第 2 季」「Season 2」「Specials」）或与主标题重复，则返回 null。
     */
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
        1 -> "一"
        2 -> "二"
        3 -> "三"
        4 -> "四"
        5 -> "五"
        6 -> "六"
        7 -> "七"
        8 -> "八"
        9 -> "九"
        10 -> "十"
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
                '零', '〇' -> 0
                '一' -> 1
                '二', '两', '兩' -> 2
                '三' -> 3
                '四' -> 4
                '五' -> 5
                '六' -> 6
                '七' -> 7
                '八' -> 8
                '九' -> 9
                else -> -1
            }
            if (digit >= 0) {
                current = digit
            } else {
                val unit = when (ch) {
                    '十' -> 10
                    '百' -> 100
                    else -> return null
                }
                total += (if (current == 0) 1 else current) * unit
                current = 0
            }
        }
        val result = total + current
        return if (result > 0) result else null
    }

    /** 生成多季/季副标题/去后缀检索词列表，提升独立篇章名及第 2 季及以上剧集的命中率。 */
    internal fun buildSeasonQueryVariants(
        rawKeyword: String,
        seasonNumber: Int?,
        seasonName: String? = null,
    ): List<String> {
        val rawKw = rawKeyword.trim()
        if (rawKw.isEmpty()) return emptyList()
        val cleaned = cleanSearchKeyword(rawKw)
        val hasSeasonInRaw = SEASON_SUFFIX_REGEX.containsMatchIn(rawKw)
        val subtitle = extractSeasonSubtitle(cleaned, seasonName)
        return buildList {
            if (!subtitle.isNullOrBlank() && cleaned.isNotBlank()) {
                add("$cleaned $subtitle")
                val splitFirst = subtitle.split('/', '／').firstOrNull()?.trim()
                if (!splitFirst.isNullOrBlank() && splitFirst != subtitle && splitFirst.length >= 2) {
                    add("$cleaned $splitFirst")
                }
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

    /** 组合主标题与服务端 OriginalTitle 的有序检索队列（主标题优先，未命中再回退原片名）。 */
    internal fun buildOnlineQueryPlan(
        keyword: String,
        originalTitle: String? = null,
        seasonNumber: Int? = null,
        seasonName: String? = null,
    ): List<String> {
        val primary = buildSeasonQueryVariants(keyword, seasonNumber, seasonName)
        val orig = originalTitle?.trim().orEmpty()
        if (orig.isEmpty() || normalizeTitleForCompare(orig) == normalizeTitleForCompare(keyword)) {
            return primary
        }
        // 原片名若为外文，仅拼接 ASCII 季副标题（如 Alicization），避免中西文混拼降低命中率
        val origSeasonName = seasonName?.takeIf { sn ->
            sn.all { it.code < 128 } || orig.any { it.code in 0x4E00..0x9FFF }
        }
        val fallback = buildSeasonQueryVariants(orig, seasonNumber, origSeasonName)
        return (primary + fallback).distinct()
    }


    /** 归一化自建弹幕服务根地址，剥离尾部斜杠与常见误粘贴的完整 API 路径后缀。 */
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

    /** 剥离聚合弹幕源常见的首尾平台标签（如 `【腾讯】`、`from tencent`、`[B站]`），保留年份与季号。 */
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
        SEASON_CN_REGEX.find(title)?.groupValues?.getOrNull(1)?.let(::parseChineseNumber)
            ?.takeIf { it in 1..50 }?.let { return it }
        SEASON_EN_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.takeIf { it in 1..50 }?.let { return it }
        SEASON_ORD_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.takeIf { it in 1..50 }?.let { return it }
        SEASON_S_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.takeIf { it in 0..50 }?.let { return it }
        if (!baseTitleHint.isNullOrBlank()) {
            val strippedTitle = stripPlatformSourceTags(title).ifBlank { title }
            val cleanCand = YEAR_PAREN_REGEX.replace(strippedTitle.trim(), " ").trim()
            val cleanBase = cleanSearchKeyword(baseTitleHint)
            if (cleanBase.isNotEmpty() && cleanCand.length > cleanBase.length &&
                cleanCand.startsWith(cleanBase, ignoreCase = true)
            ) {
                val tail = cleanCand.substring(cleanBase.length)
                TRAILING_ROMAN_SEASON_REGEX.find(tail)?.groupValues?.getOrNull(1)?.uppercase()?.let { roman ->
                    return when (roman) {
                        "II", "Ⅱ" -> 2
                        "III", "Ⅲ" -> 3
                        "IV", "Ⅳ" -> 4
                        "V", "Ⅴ" -> 5
                        "VI", "Ⅵ" -> 6
                        else -> null
                    }
                }
                TRAILING_ARABIC_SEASON_REGEX.find(tail)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
            }
        }
        return null
    }

    internal fun isPromoExtraEpisode(title: String): Boolean {
        if (title.isBlank()) return false
        return PROMO_EXTRA_EN_REGEX.containsMatchIn(title) ||
            PROMO_EXTRA_CN_REGEX.containsMatchIn(title)
    }

    internal fun isSpecialOrExtraEpisode(title: String): Boolean {
        if (title.isBlank()) return false
        return isPromoExtraEpisode(title) ||
            SPECIAL_EP_EN_REGEX.containsMatchIn(title) ||
            SPECIAL_EP_CN_REGEX.containsMatchIn(title) ||
            FRACTIONAL_EP_REGEX.containsMatchIn(title)
    }

    /** 提取带有明确集数标记（S01E05 / 第N话 / EP05 / #05）的正片集号，不含行首裸数字（用于区分数字开头电影名）。 */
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

    /**
     * 严格提取正片集号：优先识别 S01E05、第N集/话、EP/Episode、#N、行首编号，
     * 明确忽略季号、年份、小数半集（如 12.5）以及标题正文中的无关数字。
     */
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

    /**
     * 严格选集：过滤 SP/OVA/预告/总集篇/小数半集，优先精确集号匹配；
     * 禁止越界或未命中时回退到 `episodes.firstOrNull()` 或盲目数组下标。
     */
    internal fun pickDandanV2Episode(
        episodes: List<DanmakuRepository.DandanV2Episode>,
        episode: Int,
        seasonNumber: Int? = null,
        isMovie: Boolean = false,
        isStandaloneSpecialAnime: Boolean = false,
    ): DanmakuRepository.DandanV2Episode? {
        if (episodes.isEmpty() || episode < 0) return null

        if (seasonNumber == 0) {
            val specials = if (isStandaloneSpecialAnime) {
                episodes.filterNot { isPromoExtraEpisode(it.episodeTitle) }
            } else {
                episodes.filter { isSpecialOrExtraEpisode(it.episodeTitle) && !isPromoExtraEpisode(it.episodeTitle) }
            }
            if (specials.isEmpty()) return null
            specials.firstOrNull { extractSpecialEpisodeNumber(it.episodeTitle) == episode }?.let { return it }
            if (episode == 1 && specials.size == 1 && extractExplicitEpisodeNumber(specials[0].episodeTitle) == null) {
                return specials[0]
            }
            return null
        }

        val regularEpisodes = episodes.filterNot { isSpecialOrExtraEpisode(it.episodeTitle) }
        if (regularEpisodes.isEmpty()) return null

        val annotated = regularEpisodes.map { ep -> ep to extractEpisodeNumber(ep.episodeTitle) }
        annotated.firstOrNull { (_, num) -> num == episode }?.let { (ep, _) -> return ep }

        if (episode == 1 && regularEpisodes.size == 1) {
            if (isMovie) {
                // 电影单集常以片名作为集名（如「007：大破天幕杀机」「12 Angry Men」「300」），只要无显式第N集/EP/S01E01 编号即可命中。
                if (extractExplicitEpisodeNumber(regularEpisodes[0].episodeTitle) == null) {
                    return regularEpisodes[0]
                }
            } else if (annotated[0].second == null) {
                return regularEpisodes[0]
            }
        }
        if (isMovie && episode == 1 && regularEpisodes.size in 2..3 &&
            regularEpisodes.all { extractExplicitEpisodeNumber(it.episodeTitle) == null }
        ) {
            val nonVariant = regularEpisodes.filter { ep ->
                VARIANT_PENALTY_TOKENS.none { ep.episodeTitle.contains(it, ignoreCase = true) }
            }
            return nonVariant.firstOrNull { "正片" in it.episodeTitle }
                ?: nonVariant.firstOrNull()
                ?: regularEpisodes.first()
        }
        if (isMovie) {
            return null
        }

        val numbered = annotated.mapNotNull { (ep, num) -> num?.let { ep to it } }
        if (numbered.isEmpty()) {
            return if (episode in 1..regularEpisodes.size) regularEpisodes[episode - 1] else null
        }

        // 续季采用连续高起始绝对集号（如第 2 季 13~24 话）时，按季内相对偏移精确换算。
        if (seasonNumber != null && seasonNumber > 1 && numbered.size == regularEpisodes.size) {
            val sorted = numbered.sortedBy { it.second }
            val minNum = sorted.first().second
            val isContiguous = sorted.zipWithNext().all { (a, b) -> b.second == a.second + 1 }
            if (minNum >= 6 && isContiguous && episode in 1..sorted.size) {
                return sorted[episode - 1].first
            }
        }
        return null
    }

    internal fun pickBestV3AnimeMatch(
        matches: List<DanmakuRepository.AnimeMatch>,
        keyword: String,
        episode: Int,
        seasonNumber: Int? = null,
        releaseYear: Int? = null,
        isMovie: Boolean? = null,
        originalTitle: String? = null,
        seasonName: String? = null,
    ): DanmakuRepository.AnimeMatch? {
        if (matches.isEmpty()) return null
        return matches
            .filter { it.animeName.isNotBlank() }
            .mapNotNull { m ->
                if (m.episodeCount > 0 && episode > m.episodeCount) return@mapNotNull null
                val score = scoreDanmakuTitle(
                    query = keyword,
                    candidateTitle = m.animeName,
                    seasonNumber = seasonNumber,
                    releaseYear = releaseYear,
                    isMovie = isMovie,
                    candidateEpisodeCount = m.episodeCount.takeIf { it > 0 },
                    originalTitle = originalTitle,
                    seasonName = seasonName,
                )
                if (score < MIN_ANIME_MATCH_SCORE) null else (m to score)
            }
            .maxByOrNull { (_, score) -> score }
            ?.first
    }

    internal fun scoreDanmakuTitle(query: String, candidateTitle: String): Int =
        scoreDanmakuTitle(
            query = query,
            candidateTitle = candidateTitle,
            seasonNumber = null,
            releaseYear = null,
            candidateType = "",
            candidateTypeDescription = "",
            isMovie = null,
            candidateEpisodeCount = null,
            originalTitle = null,
            seasonName = null,
        )

    internal fun scoreDanmakuTitle(
        query: String,
        candidateTitle: String,
        seasonNumber: Int? = null,
        releaseYear: Int? = null,
        candidateType: String = "",
        candidateTypeDescription: String = "",
        isMovie: Boolean? = null,
        candidateEpisodeCount: Int? = null,
        originalTitle: String? = null,
        seasonName: String? = null,
    ): Int {
        val primaryScore = scoreDanmakuTitleSingle(
            query = query,
            candidateTitle = candidateTitle,
            seasonNumber = seasonNumber,
            releaseYear = releaseYear,
            candidateType = candidateType,
            candidateTypeDescription = candidateTypeDescription,
            isMovie = isMovie,
            candidateEpisodeCount = candidateEpisodeCount,
            seasonName = seasonName,
        )
        val orig = originalTitle?.trim().orEmpty()
        if (orig.isEmpty() || normalizeTitleForCompare(orig) == normalizeTitleForCompare(query)) {
            return primaryScore
        }
        val origScore = scoreDanmakuTitleSingle(
            query = orig,
            candidateTitle = candidateTitle,
            seasonNumber = seasonNumber,
            releaseYear = releaseYear,
            candidateType = candidateType,
            candidateTypeDescription = candidateTypeDescription,
            isMovie = isMovie,
            candidateEpisodeCount = candidateEpisodeCount,
            seasonName = seasonName,
        )
        return maxOf(primaryScore, origScore)
    }

    private fun scoreDanmakuTitleSingle(
        query: String,
        candidateTitle: String,
        seasonNumber: Int?,
        releaseYear: Int?,
        candidateType: String,
        candidateTypeDescription: String,
        isMovie: Boolean?,
        candidateEpisodeCount: Int?,
        seasonName: String?,
    ): Int {
        val candYear = extractYear(candidateTitle)
        val cleanedCandidate = stripPlatformSourceTags(candidateTitle).ifBlank { candidateTitle }
        val nq = query.lowercase().replace(TITLE_NOISE_REGEX, "")
        val nt = cleanedCandidate.lowercase().replace(TITLE_NOISE_REGEX, "")
        if (nq.isEmpty() || nt.isEmpty()) return -100

        val baseQuery = cleanSearchKeyword(query)
        val candSeason = extractSeasonNumber(cleanedCandidate, baseTitleHint = baseQuery)
        val baseCandRaw = cleanSearchKeyword(cleanedCandidate).let { cleaned ->
            if (candSeason != null && baseQuery.isNotEmpty() && cleaned.length > baseQuery.length &&
                cleaned.startsWith(baseQuery, ignoreCase = true)
            ) {
                val tail = cleaned.substring(baseQuery.length)
                if (TRAILING_ROMAN_SEASON_REGEX.matches(tail) || TRAILING_ARABIC_SEASON_REGEX.matches(tail)) {
                    baseQuery
                } else {
                    cleaned
                }
            } else {
                cleaned
            }
        }
        val nbq = baseQuery.lowercase().replace(TITLE_NOISE_REGEX, "")
        val nbt = baseCandRaw.lowercase().replace(TITLE_NOISE_REGEX, "")

        var score = when {
            nt == nq -> 100
            nbq.isNotEmpty() && nbt == nbq -> 85
            nt.startsWith(nq) -> 55 - minOf((nt.length - nq.length) * 3, 25)
            nbq.length >= 2 && nbt.startsWith(nbq) -> 45 - minOf((nbt.length - nbq.length) * 3, 20)
            nq.length >= 2 && nq.startsWith(nt) -> {
                val remainder = nq.removePrefix(nt)
                if (remainder.all { it.isDigit() }) {
                    // 查询词带明确续集数字（如「流浪地球2」）而候选是无数字首部，禁止错配
                    -40
                } else if (nt.length >= 2 && nt.length * 2 >= nq.length) {
                    20
                } else {
                    -20
                }
            }
            nq.length >= 2 && nt.contains(nq) -> 25 - minOf((nt.length - nq.length) * 2, 20)
            else -> -60
        }

        val seasonSub = extractSeasonSubtitle(baseQuery, seasonName)
        val normSubParts = seasonSub
            ?.split('/', '／')
            ?.map { it.lowercase().replace(TITLE_NOISE_REGEX, "") }
            ?.filter { it.length >= 2 }
            .orEmpty()
        val candMatchesSeasonSub = normSubParts.any { part -> nt.contains(part) }

        val querySeason = seasonNumber ?: extractSeasonNumber(query)
        val queryHasFinal = FINAL_SEASON_REGEX.containsMatchIn(query) ||
            (!seasonName.isNullOrBlank() && FINAL_SEASON_REGEX.containsMatchIn(seasonName))
        val candHasFinal = FINAL_SEASON_REGEX.containsMatchIn(cleanedCandidate)
        when {
            querySeason != null && querySeason > 1 -> {
                when {
                    candMatchesSeasonSub -> score += 35
                    candSeason == querySeason -> score += 30
                    candSeason != null && candSeason != querySeason -> score -= 110
                    candSeason == null && nbt == nbq && !candHasFinal -> score -= 110
                    normSubParts.isNotEmpty() -> score -= 60
                }
            }
            querySeason == 1 -> {
                when {
                    candMatchesSeasonSub -> score += 35
                    candSeason == 1 -> score += 20
                    candSeason != null && candSeason > 1 -> score -= 110
                    candHasFinal && !queryHasFinal -> score -= 85
                    candSeason == null -> score += 10
                }
            }
            querySeason == 0 -> {
                if (candMatchesSeasonSub) score += 20
                if (candidateType.equals("ova", ignoreCase = true) ||
                    candidateType.equals("tvspecial", ignoreCase = true) ||
                    SPINOFF_PENALTY_TOKENS.any { candidateTitle.contains(it, ignoreCase = true) }
                ) {
                    score += 25
                }
            }
            else -> {
                if (candMatchesSeasonSub) score += 35
                if (candSeason != null && candSeason > 1) score -= 110
                if (candHasFinal && !queryHasFinal) score -= 85
            }
        }

        for (tok in VARIANT_PENALTY_TOKENS) {
            if (cleanedCandidate.contains(tok, ignoreCase = true) && !query.contains(tok, ignoreCase = true)) {
                score -= 40
            }
        }
        if (isMovie != true && querySeason != 0) {
            for (tok in SPINOFF_PENALTY_TOKENS) {
                if (cleanedCandidate.contains(tok, ignoreCase = true) && !query.contains(tok, ignoreCase = true)) {
                    score -= 45
                }
            }
        }

        val normType = candidateType.trim().lowercase()
        val descMovie = candidateTypeDescription.contains("电影") ||
            candidateTypeDescription.contains("剧场版") ||
            candidateTypeDescription.contains("movie", ignoreCase = true) ||
            candidateTypeDescription.contains("film", ignoreCase = true)
        val descSeries = candidateTypeDescription.contains("TV", ignoreCase = true) ||
            candidateTypeDescription.contains("电视剧") ||
            candidateTypeDescription.contains("网剧") ||
            candidateTypeDescription.contains("番剧") ||
            candidateTypeDescription.contains("动漫") ||
            candidateTypeDescription.contains("剧集") ||
            candidateTypeDescription.contains("动画") ||
            candidateTypeDescription.contains("series", ignoreCase = true) ||
            candidateTypeDescription.contains("drama", ignoreCase = true) ||
            candidateTypeDescription.contains("anime", ignoreCase = true)
        val isMovieType = normType == "movie" || normType == "film" || descMovie
        val isSeriesType = normType == "tvseries" || normType == "web" ||
            normType == "tv" || normType == "series" || normType == "drama" || normType == "anime" ||
            descSeries
        when (isMovie) {
            true -> {
                if (isMovieType || cleanedCandidate.contains("剧场版") || cleanedCandidate.contains("电影版")) {
                    score += 25
                }
                if (isSeriesType) {
                    score -= 45
                }
                if (candidateEpisodeCount != null) {
                    when {
                        candidateEpisodeCount >= 4 -> score -= 105
                        candidateEpisodeCount == 3 -> score -= 20
                    }
                }
            }
            false -> {
                if (querySeason != 0 && isMovieType) {
                    score -= 105
                } else if (isSeriesType) {
                    score += 10
                }
            }
            null -> {
                if (querySeason != null && querySeason >= 1 && (normType == "movie" || normType == "film" || normType == "ova" || normType == "musicvideo")) {
                    score -= 45
                }
            }
        }

        if (releaseYear != null && candYear != null) {
            val diff = kotlin.math.abs(candYear - releaseYear)
            when {
                diff <= 1 -> score += 15
                isMovie == true && diff >= 5 -> score -= 110
                diff >= 3 -> score -= 35
            }
        }
        return score
    }


    /** 在视频同目录及应用 `danmaku/` 目录中定位本地 XML 弹幕文件。 */
    internal fun findLocalXmlFiles(
        streamUrl: String?,
        localDanmakuDir: File?,
        itemId: String?,
        keyword: String,
        episode: Int,
        seasonNumber: Int? = null,
    ): List<File> {
        val found = linkedSetOf<File>()
        if (!streamUrl.isNullOrBlank()) {
            val mediaFile = when {
                streamUrl.startsWith("file:", ignoreCase = true) ->
                    runCatching { File(URI(streamUrl)) }.getOrNull()
                        ?: runCatching { URI(streamUrl).path?.let(::File) }.getOrNull()
                streamUrl.startsWith("/") -> File(streamUrl)
                else -> null
            }
            if (mediaFile != null) {
                val parent = mediaFile.parentFile
                val stem = mediaFile.nameWithoutExtension
                if (parent != null && stem.isNotBlank()) {
                    listOf(
                        File(parent, "$stem.xml"),
                        File(parent, "$stem.danmaku.xml"),
                    ).filter { it.isFile && it.canRead() }.forEach { found += it }
                }
            }
        }
        if (localDanmakuDir != null && localDanmakuDir.isDirectory) {
            val safeKeyword = keyword.trim().replace(INVALID_FILE_CHARS, "_")
            val sPad = seasonNumber?.toString()?.padStart(2, '0')
            val ePad = episode.toString().padStart(2, '0')
            val exactCandidates = buildList {
                itemId?.trim()?.takeIf { it.isNotEmpty() }?.let { add("$it.xml") }
                if (safeKeyword.isNotEmpty()) {
                    when {
                        seasonNumber != null && seasonNumber > 1 -> {
                            add("${safeKeyword}_S${sPad}E${ePad}.xml")
                            add("${safeKeyword}_S${seasonNumber}E${episode}.xml")
                            add("${safeKeyword}_第${seasonNumber}季_$episode.xml")
                        }
                        seasonNumber == 0 -> {
                            add("${safeKeyword}_S00E${ePad}.xml")
                            add("${safeKeyword}_SP$episode.xml")
                        }
                        else -> {
                            add("${safeKeyword}_$episode.xml")
                            add("$safeKeyword - $episode.xml")
                            if (episode == 1) add("$safeKeyword.xml")
                        }
                    }
                }
            }
            exactCandidates.map { File(localDanmakuDir, it) }
                .filter { it.isFile && it.canRead() }
                .forEach { found += it }

            val normKw = safeKeyword.lowercase()
            if (normKw.isNotEmpty()) {
                localDanmakuDir.listFiles { f -> f.isFile && f.canRead() && f.extension.equals("xml", true) }
                    ?.filter { f ->
                        val lowerStem = f.nameWithoutExtension.lowercase()
                        val strippedLower = LOCAL_LEADING_GROUP_REGEX.replace(lowerStem, "")
                        if (!strippedLower.startsWith(normKw)) return@filter false
                        val tail = strippedLower.substring(normKw.length)
                        if (tail.isNotEmpty()) {
                            val firstChar = tail[0]
                            val isDelim = firstChar in " _-.([（【·:："
                            val kwEndsCjk = normKw.last().code >= 0x2E80
                            val directMarker = kwEndsCjk && LOCAL_DIRECT_MARKER_REGEX.containsMatchIn(tail)
                            if (!isDelim && !directMarker) return@filter false
                        }
                        // 剥离分隔符、可选年份与显式季标识后，剩余部分必须是合法集号/特别篇或空串，禁止续集/外传串片。
                        var epPart = tail.trimStart(' ', '_', '-', '.', '·', ':', '：', '　')
                        epPart = LOCAL_LEADING_YEAR_REGEX.replace(epPart, "")
                        epPart = LOCAL_LEADING_SEASON_REGEX.replace(epPart, "")
                        if (epPart.isNotEmpty() && !LOCAL_VALID_EP_START_REGEX.containsMatchIn(epPart)) {
                            return@filter false
                        }
                        if (epPart.firstOrNull()?.isDigit() == true &&
                            (extractExplicitEpisodeNumber(epPart) != null || extractSeasonNumber(epPart) != null)
                        ) {
                            return@filter false
                        }
                        // 文件名末尾单独数字通常是集号而非季号，此处仅识别显式季标识（第X季/Season/S02）
                        val fileSeason = extractSeasonNumber(strippedLower, baseTitleHint = null)
                        when {
                            seasonNumber != null && seasonNumber > 1 -> {
                                if (fileSeason != seasonNumber) return@filter false
                            }
                            seasonNumber == 1 -> {
                                if (fileSeason != null && fileSeason != 1) return@filter false
                            }
                            seasonNumber == 0 -> {
                                if (fileSeason != 0 && !isSpecialOrExtraEpisode(tail)) return@filter false
                            }
                            else -> {
                                if (fileSeason != null && fileSeason > 1) return@filter false
                            }
                        }
                        if (seasonNumber == 0) {
                            val spEp = extractSpecialEpisodeNumber(epPart) ?: extractEpisodeNumber(epPart)
                            spEp == episode
                        } else {
                            if (isSpecialOrExtraEpisode(tail)) return@filter false
                            val extractedEp = extractEpisodeNumber(epPart)
                                ?: LOCAL_TAIL_EP_REGEX.find(tail)?.groupValues?.getOrNull(1)?.toIntOrNull()
                                    ?.takeIf { it !in 1900..2099 }
                            if (extractedEp != null) {
                                extractedEp == episode
                            } else {
                                epPart.isEmpty() && episode == 1 && (seasonNumber == null || seasonNumber == 1)
                            }
                        }
                    }
                    ?.forEach { found += it }
            }
        }
        return found.toList()
    }
}
