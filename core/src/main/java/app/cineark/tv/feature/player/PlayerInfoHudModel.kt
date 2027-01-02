package app.cineark.tv.feature.player

import androidx.compose.runtime.Immutable
import androidx.media3.common.C
import androidx.media3.common.Format
import app.cineark.tv.core.model.DvProfileRisk
import app.cineark.tv.core.model.classifyDvProfileRisk
import app.cineark.tv.core.model.isDolbyVisionRange
import app.cineark.tv.core.model.normalizeDvProfile
import app.cineark.tv.feature.player.audio.AudioOutputHudTone
import app.cineark.tv.feature.player.dv.ActiveDvOutputPath
import app.cineark.tv.feature.player.dv.DetectedDvElType
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.formatTrackLanguageName
import java.net.URI
import java.util.Locale
import kotlin.math.abs

/** 播放信息 HUD 文案视觉语气。 */
enum class HudTextTone {
    PRIMARY,
    INFO,
    WARNING,
}

/** 播放信息单行内带局部着色语气的文本片段。 */
@Immutable
data class HudStyledSegment(
    val text: String,
    val tone: HudTextTone = HudTextTone.PRIMARY,
)

/** 播放信息标题栏右侧胶囊徽章（如杜比兼容状态）。 */
@Immutable
data class HudHeaderBadge(
    val text: String,
    val tone: HudTextTone,
)

/** 播放信息单行模型（固定两字标签 + 多段局部着色内容）。 */
@Immutable
data class PlayerInfoHudRow(
    val label: String,
    val segments: List<HudStyledSegment>,
    val maxLines: Int = 2,
)

/** TV 端与移动端共享的播放信息 HUD 完整展示模型。 */
@Immutable
data class PlayerInfoHudModel(
    val headerBadge: HudHeaderBadge?,
    val rows: List<PlayerInfoHudRow>,
)

/** 格式化 HUD 码率（>= 1 Mbps 显示 1 位小数 Mbps，否则 kbps）。 */
fun formatHudBitrate(bps: Long): String? {
    if (bps <= 0L) return null
    return if (bps >= 1_000_000L) {
        String.format(Locale.ROOT, "%.1f Mbps", bps / 1_000_000.0)
    } else {
        "${(bps / 1_000L).coerceAtLeast(1L)} kbps"
    }
}

/** 格式化 HUD 文件体积（如 58.4 GB / 820 MB）。 */
fun formatHudFileSize(bytes: Long): String? {
    if (bytes <= 0L) return null
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    return when {
        gb >= 1.0 -> "${String.format(Locale.ROOT, "%.2f", gb).trimEnd('0').trimEnd('.')} GB"
        bytes >= 1024L * 1024L -> "${bytes / (1024L * 1024L)} MB"
        else -> "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    }
}

/** 格式化 HUD 帧率（如 23.98 fps / 24 fps / 60 fps）。 */
fun formatHudFps(fps: Float): String? {
    if (!fps.isFinite() || fps <= 0f) return null
    val rounded = kotlin.math.round(fps)
    return if (abs(fps - rounded) < 0.02f) {
        "${rounded.toInt()} fps"
    } else {
        String.format(Locale.ROOT, "%.2f fps", fps)
    }
}

/** 将 Emby / Jellyfin 转码原因枚举映射为简洁中文。 */
fun formatTranscodeReasonLabel(raw: String): String {
    val key = raw.trim()
    if (key.isEmpty()) return ""
    return when (key.lowercase(Locale.ROOT)) {
        "containerbitrateexceedslimit", "videobitrateexceedslimit" -> "码率超限"
        "audiocodecnotsupported" -> "音频编码不兼容"
        "videocodecnotsupported" -> "视频编码不兼容"
        "containernotsupported" -> "容器不兼容"
        "subtitlecodecnotsupported" -> "字幕需烧录"
        "videorangenotsupported", "videorangetypenotsupported" -> "HDR 不兼容"
        "audiochannelsnotsupported" -> "声道不兼容"
        "audiobitdepthnotsupported" -> "音频位深不兼容"
        "audiosampleratenotsupported" -> "采样率不兼容"
        "videoprofilenotsupported" -> "视频规格不兼容"
        "videolevelnotsupported" -> "视频等级超限"
        "videobitdepthnotsupported" -> "色深不兼容"
        "videoresolutionnotsupported" -> "分辨率超限"
        "videoframeratenotsupported" -> "帧率超限"
        "anamorphicvideonotsupported" -> "像素比例不兼容"
        "interlacedvideonotsupported" -> "隔行扫描不兼容"
        "directplayerror" -> "直连失败回退"
        else -> key
    }
}

/** 从 URL 提取协议（HTTPS/HTTP）与脱敏主机名（不含路径、查询参数与令牌）。 */
internal fun extractSanitizedUrlParts(rawUrl: String?): Pair<String?, String?> {
    val trimmed = rawUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null to null
    return runCatching {
        val uri = URI(trimmed)
        val scheme = uri.scheme?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        val host = uri.host?.trim()?.takeIf { it.isNotEmpty() }
        scheme to host
    }.getOrElse { null to null }
}

private fun formatProfileLevel(videoProfile: String?, videoLevel: String?): String? {
    val profile = videoProfile?.trim()?.takeIf { it.isNotEmpty() }
    val rawLevel = videoLevel?.trim()?.takeIf { it.isNotEmpty() }
    val level = rawLevel?.let { lvl ->
        when {
            lvl.startsWith("L", ignoreCase = true) -> "L${lvl.substring(1)}"
            lvl.matches(Regex("""\d+(?:\.\d+)?""")) -> "L$lvl"
            else -> lvl
        }
    }
    return when {
        profile != null && level != null -> "$profile@$level"
        profile != null -> profile
        level != null -> level
        else -> null
    }
}

private fun appendProfileLevelToVideoCodec(baseCodec: String?, profileLevel: String?): String? {
    if (baseCodec.isNullOrBlank()) return profileLevel
    if (profileLevel.isNullOrBlank()) return baseCodec
    if (baseCodec.contains(profileLevel, ignoreCase = true)) return baseCodec
    return if (baseCodec.endsWith(")")) {
        "${baseCodec.dropLast(1)} $profileLevel)"
    } else {
        "$baseCodec $profileLevel"
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun normalizeColorSpaceLabel(videoColorSpace: Int, serverColorSpace: String?): String? {
    when (videoColorSpace) {
        C.COLOR_SPACE_BT2020 -> return "BT.2020"
        C.COLOR_SPACE_BT709 -> return "BT.709"
        C.COLOR_SPACE_BT601 -> return "BT.601"
    }
    val raw = serverColorSpace?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val lower = raw.lowercase(Locale.ROOT)
    return when {
        "2020" in lower -> "BT.2020"
        "709" in lower -> "BT.709"
        "p3" in lower -> "DCI-P3"
        "601" in lower || "170m" in lower || "470bg" in lower -> "BT.601"
        else -> raw.uppercase(Locale.ROOT)
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun normalizeDynamicRangeLabel(
    isDv: Boolean,
    videoColorTransfer: Int,
    serverVideoRange: String?,
): String? {
    if (isDv) return "杜比视界"
    val trimmedServer = serverVideoRange?.trim()?.takeIf { it.isNotEmpty() }
    val serverLower = trimmedServer?.lowercase(Locale.ROOT).orEmpty()
    when (videoColorTransfer) {
        C.COLOR_TRANSFER_ST2084 -> {
            return if ("hdr10+" in serverLower || "hdr10plus" in serverLower) "HDR10+" else "HDR10"
        }
        C.COLOR_TRANSFER_HLG -> return "HLG"
        C.COLOR_TRANSFER_SDR, C.COLOR_TRANSFER_SRGB -> {
            // 若服务端未标注 HDR，明确显示 SDR
            if (trimmedServer == null || serverLower == "sdr") return "SDR"
        }
    }
    return when {
        trimmedServer == null -> null
        "hdr10+" in serverLower || "hdr10plus" in serverLower -> "HDR10+"
        "hdr10" in serverLower -> "HDR10"
        "hlg" in serverLower -> "HLG"
        "hdr" in serverLower -> "HDR"
        "sdr" in serverLower -> "SDR"
        else -> trimmedServer
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun formatTransferCurveLabel(
    videoColorTransfer: Int,
    serverColorSpace: String?,
    dynamicRange: String?,
): String? {
    when (videoColorTransfer) {
        C.COLOR_TRANSFER_ST2084 -> return "PQ"
        C.COLOR_TRANSFER_HLG -> return if (dynamicRange.equals("HLG", ignoreCase = true)) null else "HLG"
    }
    val lower = serverColorSpace?.trim()?.lowercase(Locale.ROOT).orEmpty()
    return when {
        "pq" in lower || "2084" in lower -> "PQ"
        "hlg" in lower || "std-b67" in lower || "b67" in lower ->
            if (dynamicRange.equals("HLG", ignoreCase = true)) null else "HLG"
        else -> null
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun formatColorRangeLabel(videoColorRange: Int): String? = when (videoColorRange) {
    C.COLOR_RANGE_LIMITED -> "Limited"
    C.COLOR_RANGE_FULL -> "Full"
    else -> null
}

private fun formatCompactDvCompatNote(
    stats: PlayerMediaStats,
    showFallbackChip: Boolean,
): Pair<String, HudTextTone>? {
    val dv = stats.dvRuntimeState
    return when (dv.activePath) {
        ActiveDvOutputPath.CONVERTED_P81 -> {
            val base = when (dv.elType) {
                DetectedDvElType.FEL -> "转 P8.1（已剥离 FEL）"
                DetectedDvElType.MEL -> "转 P8.1（已剥离 MEL）"
                else -> "转 P8.1"
            }
            base to HudTextTone.INFO
        }
        ActiveDvOutputPath.CONVERTED_HDR10 -> "转 HDR10（已剥离 EL/RPU）" to HudTextTone.WARNING
        ActiveDvOutputPath.FALLBACK_HDR10 -> {
            val reason = dv.fallbackReason?.trim()?.takeIf { it.isNotEmpty() }
            val text = if (reason != null) "降级基础层（$reason）" else "降级基础层"
            text to HudTextTone.WARNING
        }
        ActiveDvOutputPath.NATIVE -> {
            if (showFallbackChip) "降级基础层" to HudTextTone.WARNING else null
        }
    }
}

private fun canonicalAudioCodecFamily(raw: String): String {
    val norm = raw.trim().lowercase(Locale.ROOT)
        .replace("atmos", "")
        .replace("-", "")
        .replace("_", "")
        .replace(" ", "")
    return when {
        norm in setOf("eac3", "dd+", "ddp", "ec3", "ec+3", "dolbydigitalplus") -> "eac3"
        norm in setOf("ac3", "dd", "dolbydigital") -> "ac3"
        norm in setOf("truehd", "mlp") -> "truehd"
        norm.startsWith("dts") -> "dts"
        norm.startsWith("pcm") || norm in setOf("lpcm", "wav") -> "pcm"
        else -> norm
    }
}

private fun isAtmosCapableAudioCodec(rawCodec: String?): Boolean {
    if (rawCodec.isNullOrBlank()) return true
    val family = canonicalAudioCodecFamily(rawCodec)
    return family in setOf("truehd", "eac3", "ac4")
}

private fun matchCurrentServerAudioTrack(
    tracks: List<MediaAudioTrack>,
    stats: PlayerMediaStats,
    selectedAudioTrackIndex: Int?,
): MediaAudioTrack? {
    if (tracks.isEmpty()) return null
    val codecLower = stats.audioCodec?.trim()?.lowercase(Locale.ROOT)
    val liveFamily = codecLower?.let(::canonicalAudioCodecFamily)
    val langLabel = stats.audioLanguage?.trim()
    val channels = stats.audioChannels

    val candidates = tracks.mapNotNull { track ->
        val trackCodec = track.codec?.trim()?.lowercase(Locale.ROOT)
        val trackFamily = trackCodec?.let(::canonicalAudioCodecFamily)
        // 若实时轨与服务端轨编码家族明确冲突，或声道数明确冲突，则禁止误匹配
        if (liveFamily != null && trackFamily != null && liveFamily != trackFamily) {
            return@mapNotNull null
        }
        if (channels > 0 && (track.channels ?: 0) > 0 && track.channels != channels) {
            return@mapNotNull null
        }
        var score = 0
        if (selectedAudioTrackIndex != null && track.audioOrderIndex == selectedAudioTrackIndex) score += 3
        val trackLang = formatTrackLanguageName(track.language)
        if (langLabel != null && trackLang == langLabel) score += 4
        if (channels > 0 && track.channels == channels) score += 3
        if (liveFamily != null && trackFamily != null && liveFamily == trackFamily) score += 4
        if (stats.audioSampleRate > 0 && track.sampleRate == stats.audioSampleRate) score += 1
        track to score
    }
    val best = candidates.maxByOrNull { it.second }
    return when {
        best != null && best.second > 0 -> best.first
        candidates.size == 1 && codecLower == null -> candidates.first().first
        else -> null
    }
}

private fun formatSampleRateKhz(hz: Int): String? {
    if (hz <= 0) return null
    return if (hz % 1000 == 0) {
        "${hz / 1000} kHz"
    } else {
        String.format(Locale.ROOT, "%.1f kHz", hz / 1000.0)
    }
}

private fun extractBaseFileName(raw: String?): String? {
    val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val leaf = trimmed.substringAfterLast('/').substringAfterLast('\\').trim()
    return leaf.takeIf { it.isNotEmpty() }
}

/** 构造 TV 端与移动端共享的 10 行专业诊断 HUD 展示模型。 */
fun buildPlayerInfoHudModel(
    stats: PlayerMediaStats,
    activeVersion: MediaVersion? = null,
    itemVideoRange: String? = null,
    itemDvProfile: String? = null,
    hasVersions: Boolean = false,
    serverName: String? = null,
    streamUrl: String? = null,
    resolvedStreamUrl: String? = null,
    effectiveStreamBitrateBps: Long? = null,
    droppedVideoFrames: Int = 0,
    bufferedAheadMs: Long = 0L,
    downloadBytesPerSec: Long = 0L,
    isNextEpisodePreloaded: Boolean = false,
    displayOutputInfo: PlayerDisplayOutputInfo = PlayerDisplayOutputInfo(),
    selectedAudioTrackIndex: Int? = null,
): PlayerInfoHudModel {
    val effectiveVideoRange = if (hasVersions) activeVersion?.videoRange else itemVideoRange
    val serverDvProfile = if (hasVersions) activeVersion?.dvProfile else itemDvProfile
    val effectiveDvProfile = normalizeDvProfile(serverDvProfile) ?: normalizeDvProfile(stats.dvProfile)
    val dvPath = stats.dvRuntimeState.activePath
    val isDvStream = effectiveDvProfile != null ||
        isDolbyVisionRange(effectiveVideoRange) ||
        isDolbyVisionCodecLabel(stats.videoCodec) ||
        dvPath != ActiveDvOutputPath.NATIVE
    val showFallbackChip = (stats.dvFallbackActive || dvPath == ActiveDvOutputPath.FALLBACK_HDR10) && isDvStream

    val headerBadge = when {
        dvPath == ActiveDvOutputPath.CONVERTED_P81 -> HudHeaderBadge("已转 P8.1", HudTextTone.INFO)
        dvPath == ActiveDvOutputPath.CONVERTED_HDR10 -> HudHeaderBadge("已转 HDR10", HudTextTone.WARNING)
        showFallbackChip -> HudHeaderBadge("已降级基础层", HudTextTone.WARNING)
        else -> null
    }

    val rows = buildList {
        // 1. 视频：分辨率 · 编码 (Profile@Level) · 视频码率
        val resText = if (stats.videoWidth > 0 && stats.videoHeight > 0) {
            "${stats.videoWidth}×${stats.videoHeight}"
        } else {
            "读取中…"
        }
        val hudVideoCodec = formatHudVideoCodec(stats, serverDvProfile)
            ?: activeVersion?.videoCodec?.trim()?.takeIf { it.isNotEmpty() }
        val profileLevel = formatProfileLevel(activeVersion?.videoProfile, activeVersion?.videoLevel)
        val videoCodecWithSpec = appendProfileLevelToVideoCodec(hudVideoCodec, profileLevel)
        val videoBitrateBps = activeVersion?.videoBitrate?.takeIf { it > 0L }
            ?: stats.videoBitrateBps.takeIf { it > 0L }
            ?: effectiveStreamBitrateBps?.takeIf { it > 0L }
        val videoBitrateText = videoBitrateBps?.let(::formatHudBitrate)
        val videoTone = when {
            dvPath == ActiveDvOutputPath.CONVERTED_P81 -> HudTextTone.INFO
            dvPath == ActiveDvOutputPath.CONVERTED_HDR10 || showFallbackChip -> HudTextTone.WARNING
            classifyDvProfileRisk(effectiveDvProfile) == DvProfileRisk.WARN -> HudTextTone.WARNING
            else -> HudTextTone.PRIMARY
        }
        add(
            PlayerInfoHudRow(
                label = "视频",
                segments = listOf(
                    HudStyledSegment(
                        listOfNotNull(resText, videoCodecWithSpec, videoBitrateText).joinToString(" · "),
                        videoTone,
                    ),
                ),
            ),
        )

        // 2. 色彩：动态范围 · 色域 · 传输曲线 · 色深 · 色彩范围
        val dynamicRange = normalizeDynamicRangeLabel(isDvStream, stats.videoColorTransfer, effectiveVideoRange)
        val colorSpace = normalizeColorSpaceLabel(stats.videoColorSpace, activeVersion?.videoColorSpace)
        val transferCurve = formatTransferCurveLabel(
            videoColorTransfer = stats.videoColorTransfer,
            serverColorSpace = activeVersion?.videoColorSpace,
            dynamicRange = dynamicRange,
        )
        val bitDepth = (stats.videoBitDepth.takeIf { it > 0 } ?: activeVersion?.videoBitDepth?.takeIf { it > 0 })
            ?.let { "${it}-bit" }
        val colorRange = formatColorRangeLabel(stats.videoColorRange)
        val colorParts = listOfNotNull(dynamicRange, colorSpace, transferCurve, bitDepth, colorRange)
        if (colorParts.isNotEmpty()) {
            add(
                PlayerInfoHudRow(
                    label = "色彩",
                    segments = listOf(HudStyledSegment(colorParts.joinToString(" · "))),
                ),
            )
        }

        // 3. 解码：硬件解码/软件解码 · 帧率 [· 丢帧 N (仅>0)] [· 杜比兼容说明]
        val decodeSegments = buildList {
            val (modeText, modeTone) = when (stats.videoDecodeMode) {
                VideoDecodeMode.HARDWARE -> "硬件解码" to HudTextTone.PRIMARY
                VideoDecodeMode.SOFTWARE -> "软件解码" to HudTextTone.WARNING
                VideoDecodeMode.UNKNOWN -> "检测中…" to HudTextTone.PRIMARY
            }
            add(HudStyledSegment(modeText, modeTone))
            val effectiveVideoFps = stats.videoFps.takeIf { it.isFinite() && it > 0f }
                ?: activeVersion?.videoFrameRate?.takeIf { it.isFinite() && it > 0f }
                ?: 0f
            formatHudFps(effectiveVideoFps)?.let { fps ->
                add(HudStyledSegment(" · $fps", HudTextTone.PRIMARY))
            }
            if (droppedVideoFrames > 0) {
                add(HudStyledSegment(" · 丢帧 $droppedVideoFrames", HudTextTone.WARNING))
            }
            formatCompactDvCompatNote(stats, showFallbackChip)?.let { (note, tone) ->
                add(HudStyledSegment(" · $note", tone))
            }
        }
        add(PlayerInfoHudRow(label = "解码", segments = decodeSegments))

        // 4. 显示：物理分辨率 · 实时刷新率 · 支持 HDR 能力
        val displayRes = if (displayOutputInfo.physicalWidth > 0 && displayOutputInfo.physicalHeight > 0) {
            "${displayOutputInfo.physicalWidth}×${displayOutputInfo.physicalHeight}"
        } else null
        val displayHz = formatRefreshRateLabel(displayOutputInfo.refreshRateHz).takeIf { it.isNotEmpty() }
        val displayHdr = displayOutputInfo.supportedHdrLabels
            .takeIf { it.isNotEmpty() }
            ?.let { "支持 ${it.joinToString("/")}" }
        val displayParts = listOfNotNull(displayRes, displayHz, displayHdr)
        if (displayParts.isNotEmpty()) {
            add(
                PlayerInfoHudRow(
                    label = "显示",
                    segments = listOf(HudStyledSegment(displayParts.joinToString(" · "))),
                ),
            )
        }

        // 5. 音频：语言 · 编码(含 Atmos) 声道 · 采样率 · 音频码率
        val matchedAudioTrack = matchCurrentServerAudioTrack(
            tracks = activeVersion?.audioTracks.orEmpty(),
            stats = stats,
            selectedAudioTrackIndex = selectedAudioTrackIndex,
        )
        val rawAudioCodec = stats.audioCodec?.takeIf { it.isNotBlank() }
        val isAtmos = isAtmosCapableAudioCodec(rawAudioCodec) && (
            stats.audioIsAtmos ||
                matchedAudioTrack?.title?.contains("atmos", ignoreCase = true) == true ||
                matchedAudioTrack?.codec?.contains("atmos", ignoreCase = true) == true
            )
        val audioCodecDisplay = when {
            rawAudioCodec == null -> null
            isAtmos && !rawAudioCodec.contains("atmos", ignoreCase = true) -> "$rawAudioCodec Atmos"
            else -> rawAudioCodec
        }
        val audioChannelLayout = formatChannelLayout(stats.audioChannels)
        val audioCodecAndChannels = listOfNotNull(audioCodecDisplay, audioChannelLayout)
            .joinToString(" ")
            .takeIf { it.isNotBlank() }
        val audioSampleRate = formatSampleRateKhz(stats.audioSampleRate)
        val audioBitrate = (stats.audioBitrateBps.takeIf { it > 0L } ?: matchedAudioTrack?.bitrate?.takeIf { it > 0L })
            ?.let(::formatHudBitrate)
        val audioLine = listOfNotNull(
            stats.audioLanguage,
            audioCodecAndChannels,
            audioSampleRate,
            audioBitrate,
        ).joinToString(" · ").ifBlank { "无音轨 / 读取中" }
        add(PlayerInfoHudRow(label = "音频", segments = listOf(HudStyledSegment(audioLine))))

        // 6. 输出：实际硬件输出路径 + 封装/位深/采样率/声道数/路由口（降级标黄、ARC 播无损温和提示）
        val audioState = stats.audioOutputState
        val (outputText, outputTone) = if (audioState != null) {
            val tone = when (
                audioState.resolveHudTone(
                    speedForcedPcm = stats.audioSpeedForcedPcm,
                    recoveryForcedPcm = stats.audioRecoveryForcedPcm,
                    trackEncoding = stats.audioTrackEncoding,
                    routeType = stats.audioOutputRoute,
                )
            ) {
                AudioOutputHudTone.WARNING -> HudTextTone.WARNING
                AudioOutputHudTone.INFO -> HudTextTone.INFO
                AudioOutputHudTone.NORMAL -> HudTextTone.PRIMARY
            }
            val text = audioState.formatDetailedHudOutput(
                speedForcedPcm = stats.audioSpeedForcedPcm,
                recoveryForcedPcm = stats.audioRecoveryForcedPcm,
                trackEncoding = stats.audioTrackEncoding,
                trackSampleRate = stats.audioTrackSampleRate,
                trackChannels = stats.audioTrackChannels,
                routeType = stats.audioOutputRoute,
            )
            text to tone
        } else {
            stats.audioOutputSummary to HudTextTone.PRIMARY
        }
        add(PlayerInfoHudRow(label = "输出", segments = listOf(HudStyledSegment(outputText, outputTone))))

        // 7. 片源：原画直连 / 转码播放(原因) · 容器 · 体积 · 总码率
        val container = stats.streamContainer.ifBlank { activeVersion?.container.orEmpty() }
            .trim()
            .takeIf { it.isNotEmpty() && !it.equals("strm", ignoreCase = true) }
            ?.uppercase(Locale.ROOT)
        val sizeText = activeVersion?.sizeBytes?.let(::formatHudFileSize)
        val totalBitrateBps = activeVersion?.bitrate?.takeIf { it > 0L }
        val totalBitrateText = totalBitrateBps
            ?.let(::formatHudBitrate)
            ?.takeIf { it != videoBitrateText }
            ?.let { "总码率 $it" }
        val sourceSegments = buildList {
            if (stats.directPlay) {
                val parts = listOfNotNull("原画直连", container, sizeText, totalBitrateText)
                add(HudStyledSegment(parts.joinToString(" · "), HudTextTone.PRIMARY))
            } else {
                val reasons = stats.transcodeReasons
                    .map(::formatTranscodeReasonLabel)
                    .filter { it.isNotEmpty() }
                    .distinct()
                val modeWithReason = if (reasons.isNotEmpty()) {
                    "转码播放（${reasons.joinToString("、")}）"
                } else {
                    "转码播放"
                }
                add(HudStyledSegment(modeWithReason, HudTextTone.WARNING))
                val tail = listOfNotNull(container, sizeText, totalBitrateText)
                if (tail.isNotEmpty()) {
                    add(HudStyledSegment(" · ${tail.joinToString(" · ")}", HudTextTone.PRIMARY))
                }
            }
        }
        add(PlayerInfoHudRow(label = "片源", segments = sourceSegments))

        // 8. 文件：精简文件名（按需显示，单行末尾省略）
        extractBaseFileName(activeVersion?.fileName)?.let { fileName ->
            add(
                PlayerInfoHudRow(
                    label = "文件",
                    segments = listOf(HudStyledSegment(fileName)),
                    maxLines = 1,
                ),
            )
        }

        // 9. 来源：服务器名 · 协议 [· 302 直链 (脱敏域名)]
        val (origScheme, origHost) = extractSanitizedUrlParts(streamUrl)
        val (resolvedScheme, resolvedHost) = extractSanitizedUrlParts(resolvedStreamUrl)
        val effectiveScheme = resolvedScheme ?: origScheme
        val isRedirected = !resolvedStreamUrl.isNullOrBlank() &&
            !streamUrl.isNullOrBlank() &&
            resolvedStreamUrl != streamUrl
        val redirectPart = if (isRedirected) {
            val hostHint = resolvedHost ?: origHost
            if (hostHint != null) "302 直链 ($hostHint)" else "302 直链"
        } else null
        val originParts = listOfNotNull(
            serverName?.trim()?.takeIf { it.isNotEmpty() },
            effectiveScheme,
            redirectPart,
        )
        if (originParts.isNotEmpty()) {
            add(
                PlayerInfoHudRow(
                    label = "来源",
                    segments = listOf(HudStyledSegment(originParts.joinToString(" · "))),
                    maxLines = 1,
                ),
            )
        }

        // 10. 缓冲：缓冲时长 · 实时下载速率 / 已就绪 [· 下集就绪]
        val bufferText = buildString {
            append(
                formatBufferHudText(
                    bufferedAheadMs = bufferedAheadMs,
                    downloadBytesPerSec = downloadBytesPerSec,
                ),
            )
            if (isNextEpisodePreloaded) {
                append(" · 下集就绪")
            }
        }
        add(PlayerInfoHudRow(label = "缓冲", segments = listOf(HudStyledSegment(bufferText))))
    }

    return PlayerInfoHudModel(
        headerBadge = headerBadge,
        rows = rows,
    )
}
