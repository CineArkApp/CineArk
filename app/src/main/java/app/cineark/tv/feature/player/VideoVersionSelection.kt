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


