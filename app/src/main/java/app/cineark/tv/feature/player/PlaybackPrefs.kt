package app.cineark.tv.feature.player

import androidx.media3.ui.AspectRatioFrameLayout
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.intro.IntroKind
import app.cineark.tv.feature.intro.IntroSegment
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaVersion

/** 多维度默认视频版本选择规则（仅在多版本片源时自动优选，不影响单版本播放）。 */
internal data class VideoVersionRule(
    val resolution: String = "不限",
    val dynamicRange: String = "不限",
    val audioCodec: String = "不限",
    val audioChannels: String = "不限",
    val bitrate: String = "最高码率",
    val priority: String = "画质优先",
) {
    companion object {
        val RES_OPTIONS = listOf("不限", "优先 4K", "封顶 1080p", "封顶 720p")
        val RANGE_OPTIONS = listOf("不限", "DV 优先", "HDR10 优先", "避开 DV", "SDR 优先")
        val AUDIO_CODEC_OPTIONS = listOf("不限", "无损源码优先", "杜比优先", "DTS 优先", "兼容优先")
        val AUDIO_CHANNEL_OPTIONS = listOf("不限", "7.1/多声道优先", "5.1 优先", "2.0 优先")
        val BITRATE_OPTIONS = listOf("最高码率", "均衡 ≤30M", "中等 ≤15M", "省流 ≤8M", "最低码率")
        val PRIORITY_OPTIONS = listOf("画质优先", "动态范围优先", "音质优先", "带宽优先")
        val PRESET_OPTIONS = listOf("影院发烧", "均衡高画质", "电视兼容优先", "流畅省流")

        fun fromSettings(s: AppSettingsStore.Settings): VideoVersionRule {
            return when (s.defaultVideoVersion.trim()) {
                "最高画质" -> VideoVersionRule(resolution = "优先 4K", bitrate = "最高码率", priority = "画质优先")
                "1080p" -> VideoVersionRule(resolution = "封顶 1080p", bitrate = "最高码率", priority = "画质优先")
                "省流" -> VideoVersionRule(resolution = "封顶 1080p", dynamicRange = "SDR 优先", audioCodec = "兼容优先", bitrate = "最低码率", priority = "带宽优先")
                else -> VideoVersionRule(
                    resolution = s.videoPrefResolution,
                    dynamicRange = s.videoPrefDynamicRange,
                    audioCodec = s.videoPrefAudioCodec,
                    audioChannels = s.videoPrefAudioChannels,
                    bitrate = s.videoPrefBitrate,
                    priority = s.videoPrefPriority,
                )
            }
        }
    }
}

/** 按多维度规则在多版本片源中软打分优选（绝不因缺少某标签返回 null）。 */
internal fun selectDefaultVideoVersion(
    versions: List<MediaVersion>,
    rule: VideoVersionRule,
): MediaVersion? {
    if (versions.isEmpty()) return null
    if (versions.size == 1) return versions.first()
    if (rule.resolution == "不限" && rule.dynamicRange == "不限" &&
        rule.audioCodec == "不限" && rule.audioChannels == "不限" &&
        rule.bitrate == "最高码率"
    ) {
        return versions.first()
    }
    val bitrateRanks = computeBitrateScores(versions, rule.bitrate)
    val weights = when (rule.priority) {
        "动态范围优先" -> intArrayOf(10_000, 1_000_000, 100, 1) // range > res > audio > bitrate
        "音质优先" -> intArrayOf(10_000, 100, 1_000_000, 1) // audio > res > range > bitrate
        "带宽优先" -> intArrayOf(100, 10, 1, 1_000_000) // bitrate > res > range > audio
        else -> intArrayOf(1_000_000, 10_000, 100, 1) // 画质优先: res > range > audio > bitrate
    }
    var bestIdx = 0
    var bestTotal = Long.MIN_VALUE
    versions.forEachIndexed { idx, ver ->
        val resScore = scoreResolution(ver, rule.resolution).toLong()
        val rangeScore = scoreDynamicRange(ver, rule.dynamicRange).toLong()
        val audioScore = (scoreAudioCodec(ver, rule.audioCodec) * 2 + scoreAudioChannels(ver, rule.audioChannels)).toLong()
        val bitrateScore = bitrateRanks[idx].toLong()
        val total = resScore * weights[0] + rangeScore * weights[1] + audioScore * weights[2] + bitrateScore * weights[3]
        if (total > bestTotal) {
            bestTotal = total
            bestIdx = idx
        }
    }
    return versions[bestIdx]
}

private fun scoreResolution(ver: MediaVersion, pref: String): Int {
    val h = parseVersionHeight(ver)
    return when (pref) {
        "优先 4K" -> when {
            h >= 2160 -> 90
            h >= 1440 -> 65
            h >= 1080 -> 45
            h >= 720 -> 25
            h > 0 -> 10
            else -> 0
        }
        "封顶 1080p" -> when {
            h == 1080 -> 90
            h in 720..1079 -> 65
            h in 1..719 -> 40
            h > 1080 -> 20
            else -> 15
        }
        "封顶 720p" -> when {
            h == 720 -> 90
            h in 1..719 -> 60
            h in 721..1080 -> 30
            h > 1080 -> 10
            else -> 15
        }
        else -> when {
            h >= 2160 -> 30
            h >= 1440 -> 25
            h >= 1080 -> 20
            h >= 720 -> 10
            else -> 5
        }
    }
}

internal fun resolveVersionRangeTag(ver: MediaVersion): String {
    val raw = listOfNotNull(ver.videoRange, ver.name).joinToString(" ").uppercase()
    val hasDv = "DOVI" in raw || "DOLBY" in raw || "DV" in raw
    val hasHdr10Plus = "HDR10+" in raw || "HDR10PLUS" in raw
    val hasHdr = hasHdr10Plus || "HDR10" in raw || "HDR" in raw || "HLG" in raw
    return when {
        hasDv && hasHdr -> "DV+HDR10"
        hasDv -> "DV"
        hasHdr10Plus -> "HDR10+"
        "HDR10" in raw -> "HDR10"
        "HLG" in raw -> "HLG"
        hasHdr -> "HDR"
        "SDR" in raw -> "SDR"
        else -> "UNKNOWN"
    }
}

private fun scoreDynamicRange(ver: MediaVersion, pref: String): Int {
    val tag = resolveVersionRangeTag(ver)
    return when (pref) {
        "DV 优先" -> when (tag) {
            "DV+HDR10" -> 95
            "DV" -> 90
            "HDR10+" -> 65
            "HDR10" -> 60
            "HDR", "HLG" -> 50
            "SDR" -> 20
            else -> 10
        }
        "HDR10 优先" -> when (tag) {
            "HDR10+" -> 95
            "HDR10" -> 90
            "DV+HDR10" -> 82
            "HDR", "HLG" -> 70
            "DV" -> 40
            "SDR" -> 25
            else -> 10
        }
        "避开 DV" -> when (tag) {
            "HDR10+", "HDR10", "HDR", "HLG" -> 90
            "SDR" -> 82
            "UNKNOWN" -> 60
            "DV+HDR10" -> 35
            "DV" -> 5
            else -> 10
        }
        "SDR 优先" -> when (tag) {
            "SDR" -> 95
            "HDR10", "HDR", "HLG" -> 45
            "DV+HDR10" -> 30
            "DV" -> 10
            else -> 40
        }
        else -> when (tag) {
            "DV+HDR10", "DV", "HDR10+", "HDR10", "HDR" -> 20
            else -> 10
        }
    }
}

private fun scoreAudioCodec(ver: MediaVersion, pref: String): Int {
    val text = (ver.audioCodecs + listOfNotNull(ver.audioSummary, ver.name)).joinToString(" ").lowercase()
    val hasLossless = "truehd" in text || "dts-hd" in text || "dts:x" in text || "dtsx" in text || "flac" in text || "pcm" in text || "lpcm" in text
    val hasTrueHd = "truehd" in text
    val hasDts = "dts" in text
    val hasDolby = hasTrueHd || "dd+" in text || "eac3" in text || "ec-3" in text || "ac3" in text || "atmos" in text || Regex("\\bdd\\b").containsMatchIn(text)
    val hasCompat = "aac" in text || "ac3" in text || "dd+" in text || "eac3" in text || Regex("\\bdd\\b").containsMatchIn(text)
    return when (pref) {
        "无损源码优先" -> when {
            hasTrueHd && "atmos" in text -> 45
            "dts:x" in text || "dtsx" in text -> 44
            hasTrueHd -> 42
            "dts-hd" in text -> 40
            "flac" in text || "pcm" in text -> 36
            hasDolby -> 22
            hasDts -> 20
            else -> 8
        }
        "杜比优先" -> when {
            hasTrueHd && "atmos" in text -> 45
            hasTrueHd -> 42
            "dd+ atmos" in text || ("atmos" in text && "dd+" in text) -> 40
            "dd+" in text || "eac3" in text -> 36
            "ac3" in text || Regex("\\bdd\\b").containsMatchIn(text) -> 30
            hasLossless -> 22
            hasDts -> 16
            else -> 8
        }
        "DTS 优先" -> when {
            "dts:x" in text || "dtsx" in text -> 45
            "dts-hd ma" in text || "dts-hd" in text -> 42
            hasDts -> 36
            hasLossless -> 22
            hasDolby -> 16
            else -> 8
        }
        "兼容优先" -> when {
            "aac" in text -> 42
            "ac3" in text || Regex("\\bdd\\b").containsMatchIn(text) -> 38
            "dd+" in text || "eac3" in text -> 34
            hasLossless -> 14
            hasDts -> 12
            else -> 20
        }
        else -> 10
    }
}

private fun scoreAudioChannels(ver: MediaVersion, pref: String): Int {
    val text = listOfNotNull(ver.audioSummary, ver.name).joinToString(" ").lowercase()
    val ch = ver.maxAudioChannels ?: when {
        "7.2" in text || "7.1" in text -> 8
        "5.1" in text -> 6
        "2.0" in text || "stereo" in text -> 2
        else -> 0
    }
    return when (pref) {
        "7.1/多声道优先" -> when {
            ch >= 8 -> 45
            ch == 6 -> 28
            ch == 2 -> 12
            else -> 5
        }
        "5.1 优先" -> when {
            ch == 6 -> 45
            ch >= 8 -> 32
            ch == 2 -> 16
            else -> 5
        }
        "2.0 优先" -> when {
            ch == 2 -> 45
            ch == 1 -> 30
            ch == 6 -> 16
            ch >= 8 -> 8
            else -> 10
        }
        else -> when {
            ch >= 8 -> 12
            ch == 6 -> 10
            else -> 5
        }
    }
}

private fun computeBitrateScores(versions: List<MediaVersion>, pref: String): List<Int> {
    val capBps = when (pref) {
        "均衡 ≤30M" -> 30_000_000L
        "中等 ≤15M" -> 15_000_000L
        "省流 ≤8M" -> 8_000_000L
        else -> null
    }
    val effective = versions.map { it.bitrate ?: it.sizeBytes ?: 0L }
    if (pref == "最低码率") {
        val sorted = effective.mapIndexed { i, b -> i to (if (b > 0L) b else Long.MAX_VALUE) }.sortedBy { it.second }
        val out = MutableList(versions.size) { 0 }
        sorted.forEachIndexed { rank, (origIdx, _) -> out[origIdx] = versions.size - rank }
        return out
    }
    if (capBps != null) {
        val within = versions.mapIndexed { i, v -> i to (v.bitrate ?: 0L) }
        val under = within.filter { it.second in 1L..capBps }.sortedByDescending { it.second }
        val over = within.filter { it.second > capBps }.sortedBy { it.second }
        val unknown = within.filter { it.second <= 0L }
        val out = MutableList(versions.size) { 0 }
        under.forEachIndexed { rank, (idx, _) -> out[idx] = 80 - rank.coerceAtMost(20) }
        unknown.forEachIndexed { rank, (idx, _) -> out[idx] = 40 - rank.coerceAtMost(10) }
        over.forEachIndexed { rank, (idx, _) -> out[idx] = (20 - rank).coerceAtLeast(1) }
        return out
    }
    // 最高码率
    val sorted = effective.mapIndexed { i, b -> i to b }.sortedByDescending { it.second }
    val out = MutableList(versions.size) { 0 }
    sorted.forEachIndexed { rank, (origIdx, _) -> out[origIdx] = (versions.size - rank) * 5 }
    return out
}

/** 视频版本分辨率高度解析与默认选流策略（兼容旧字符串重载）。 */
internal fun selectDefaultVideoVersion(
    versions: List<MediaVersion>,
    preference: String,
): MediaVersion? {
    if (versions.isEmpty()) return null
    if (versions.size == 1) return versions.first()
    return when (preference.trim()) {
        "最高画质" -> versions.maxWithOrNull(
            compareBy<MediaVersion>(
                { parseVersionHeight(it) },
                { it.bitrate ?: it.sizeBytes ?: 0L },
            ),
        )
        "1080p" -> {
            val exact1080 = versions.filter { parseVersionHeight(it) == 1080 }
            if (exact1080.isNotEmpty()) {
                exact1080.maxByOrNull { it.bitrate ?: it.sizeBytes ?: 0L }
            } else {
                val under = versions.filter { parseVersionHeight(it) in 1..1079 }
                if (under.isNotEmpty()) {
                    under.maxWithOrNull(
                        compareBy<MediaVersion>({ parseVersionHeight(it) }, { it.bitrate ?: it.sizeBytes ?: 0L }),
                    )
                } else {
                    versions.minWithOrNull(
                        compareBy<MediaVersion>(
                            { parseVersionHeight(it).takeIf { h -> h > 0 } ?: Int.MAX_VALUE },
                            { it.bitrate ?: it.sizeBytes ?: Long.MAX_VALUE },
                        ),
                    )
                }
            }
        }
        "省流" -> versions.minWithOrNull(
            compareBy<MediaVersion>(
                { it.bitrate ?: it.sizeBytes ?: Long.MAX_VALUE },
                { parseVersionHeight(it).takeIf { h -> h > 0 } ?: Int.MAX_VALUE },
            ),
        )
        else -> versions.firstOrNull()
    }
}

internal fun parseVersionHeight(version: MediaVersion): Int {
    val text = listOfNotNull(version.resolution, version.name).joinToString(" ").lowercase()
    return when {
        "4k" in text || "2160" in text -> 2160
        "1440" in text || "2k" in text -> 1440
        "1080" in text -> 1080
        "720" in text -> 720
        "480" in text -> 480
        else -> HEIGHT_REGEX.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    }
}

private val HEIGHT_REGEX = Regex("\\b(\\d{3,4})p\\b")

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

/** 进度条片头/片尾高亮区间（归一化比例 0f..1f）。 */
internal data class SegmentMarkerRange(
    val kind: IntroKind,
    val startFrac: Float,
    val endFrac: Float,
)

internal fun computeSegmentMarkerRanges(
    segments: List<IntroSegment>,
    durationMs: Long,
): List<SegmentMarkerRange> {
    if (durationMs <= 0L || segments.isEmpty()) return emptyList()
    return segments.mapNotNull { seg ->
        if (seg.endMs <= seg.startMs || seg.startMs >= durationMs) return@mapNotNull null
        val start = (seg.startMs.toFloat() / durationMs).coerceIn(0f, 1f)
        val end = (seg.endMs.toFloat() / durationMs).coerceIn(start, 1f)
        if (end <= start) null else SegmentMarkerRange(seg.kind, start, end)
    }
}

/** 播放页画面比例模式。 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
enum class PlayerAspectMode(
    val label: String,
    val shortLabel: String,
    val resizeMode: Int,
) {
    FIT("适应屏幕", "适应", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    ZOOM("填满裁切", "填满", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
    FILL("拉伸铺满", "拉伸", AspectRatioFrameLayout.RESIZE_MODE_FILL),
    ;

    fun next(): PlayerAspectMode = entries[(ordinal + 1) % entries.size]
}

/** 格式化播放页主标题（单集显示「剧名 · S1:E58 集名」，电影显示片名）。 */
internal fun formatPlayerDisplayTitle(item: LibraryItem): String {
    if (item.type == ItemType.EPISODE) {
        val se = buildString {
            item.parentIndexNumber?.let { append("S$it:") }
            item.indexNumber?.let { append("E$it") }
        }
        val epPart = listOf(se, item.name.trim()).filter { it.isNotBlank() }.joinToString(" ")
        val series = item.seriesName?.trim().orEmpty()
        return when {
            series.isNotBlank() && epPart.isNotBlank() -> "$series · $epPart"
            series.isNotBlank() -> series
            epPart.isNotBlank() -> epPart
            else -> "正在播放"
        }
    }
    return item.name.ifBlank { "正在播放" }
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

/** 播放页返回键分层动作（确保子面板先退回父面板，不越级退出播放器）。 */
internal enum class PlayerBackAction {
    BLOCKED_BY_LOCK,
    POP_PANEL_SUB,
    CLOSE_PANEL,
    CLOSE_EPISODES,
    CLOSE_INFO_HUD,
    CANCEL_SEEK_PREVIEW,
    HIDE_OSD,
    DISMISS_SKIP_PROMPT,
    EXIT_PLAYER,
}

internal fun resolvePlayerBackAction(
    hasPanelSub: Boolean,
    hasPanel: Boolean,
    episodeDrawerVisible: Boolean,
    infoHudVisible: Boolean,
    seekPreviewActive: Boolean,
    osdVisible: Boolean,
    panelOpenedDirectlyToSub: Boolean = false,
    skipPromptVisible: Boolean = false,
    screenLocked: Boolean = false,
): PlayerBackAction = when {
    screenLocked -> PlayerBackAction.BLOCKED_BY_LOCK
    hasPanelSub && !panelOpenedDirectlyToSub -> PlayerBackAction.POP_PANEL_SUB
    hasPanel -> PlayerBackAction.CLOSE_PANEL
    episodeDrawerVisible -> PlayerBackAction.CLOSE_EPISODES
    infoHudVisible -> PlayerBackAction.CLOSE_INFO_HUD
    seekPreviewActive -> PlayerBackAction.CANCEL_SEEK_PREVIEW
    osdVisible -> PlayerBackAction.HIDE_OSD
    skipPromptVisible -> PlayerBackAction.DISMISS_SKIP_PROMPT
    else -> PlayerBackAction.EXIT_PLAYER
}

/** 窗口失焦暂停追踪器：仅恢复因失焦而被自动暂停的播放，绝不强行恢复用户手动暂停的视频。 */
internal class WindowFocusPlaybackTracker {
    private var pausedByWindowFocus = false

    /** 失去窗口焦点时调用；返回 true 表示调用方应执行 pause()。 */
    fun onFocusLost(wasPlayWhenReady: Boolean): Boolean {
        if (wasPlayWhenReady) {
            pausedByWindowFocus = true
            return true
        }
        pausedByWindowFocus = false
        return false
    }

    /** 重新获得窗口焦点时调用；返回 true 表示调用方应执行 play()。 */
    fun onFocusGained(): Boolean {
        val shouldResume = pausedByWindowFocus
        pausedByWindowFocus = false
        return shouldResume
    }

    fun reset() {
        pausedByWindowFocus = false
    }
}

/** 选集分段区间（≤15 集单段；16–100 集每 20 集一段；>100 集每 50 集一段）。 */
internal data class EpisodeRangeBucket(
    val startIndex: Int,
    val endIndexExclusive: Int,
    val label: String,
)

internal fun buildEpisodeRangeBuckets(episodes: List<LibraryItem>): List<EpisodeRangeBucket> {
    val total = episodes.size
    if (total == 0) return emptyList()
    val bucketSize = when {
        total <= 15 -> total
        total <= 100 -> 20
        else -> 50
    }
    val result = mutableListOf<EpisodeRangeBucket>()
    var start = 0
    while (start < total) {
        val end = (start + bucketSize).coerceAtMost(total)
        val firstNum = episodes[start].indexNumber ?: (start + 1)
        val lastNum = episodes[end - 1].indexNumber ?: end
        val label = if (firstNum == lastNum) "$firstNum" else "$firstNum-$lastNum"
        result += EpisodeRangeBucket(start, end, label)
        start = end
    }
    return result
}

internal fun findEpisodeBucketIndex(
    buckets: List<EpisodeRangeBucket>,
    episodes: List<LibraryItem>,
    currentItemId: String?,
): Int {
    if (buckets.isEmpty()) return 0
    val epIdx = currentItemId?.let { id -> episodes.indexOfFirst { it.id == id } } ?: -1
    if (epIdx < 0) return 0
    return buckets.indexOfFirst { epIdx in it.startIndex until it.endIndexExclusive }.coerceAtLeast(0)
}

/** 长按/连按快进退加速步进（1x → 2x → 4x，上限 120s）。 */
internal fun computeAcceleratedSeekStepMs(
    baseStepMs: Long,
    consecutiveCount: Int,
): Long {
    val base = baseStepMs.coerceAtLeast(5_000L)
    val multiplier = when {
        consecutiveCount >= 7 -> 4L
        consecutiveCount >= 3 -> 2L
        else -> 1L
    }
    return (base * multiplier).coerceAtMost(120_000L)
}

/** 2 秒双击返回防误触守卫。 */
internal class DoubleBackExitGuard(private val windowMs: Long = 2_000L) {
    private var lastPressAtMs: Long = -1L

    /** 返回 true 表示应立即退出播放页；false 表示首次按键仅显示「再按一次返回退出」提示。 */
    fun onBackPressed(nowMs: Long, enabled: Boolean): Boolean {
        if (!enabled) {
            lastPressAtMs = -1L
            return true
        }
        if (lastPressAtMs >= 0L && (nowMs - lastPressAtMs) in 0L..windowMs) {
            lastPressAtMs = -1L
            return true
        }
        lastPressAtMs = nowMs
        return false
    }

    fun reset() {
        lastPressAtMs = -1L
    }
}

/** 过滤 Wikipedia 消歧义页面（例如「西都可以指：…」）。 */
internal fun isWikipediaDisambiguation(pageType: String?, extract: String): Boolean {
    if (pageType.equals("disambiguation", ignoreCase = true)) return true
    val lower = extract.lowercase()
    return "可以指：" in extract || "可以指:" in extract || "may refer to:" in lower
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
        version.videoRange?.trim()?.takeIf { it.isNotEmpty() },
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
