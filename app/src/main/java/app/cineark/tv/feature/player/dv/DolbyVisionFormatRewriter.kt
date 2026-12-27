package app.cineark.tv.feature.player.dv

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import app.cineark.tv.core.model.extractDvProfileFromCodecs
import app.cineark.tv.core.model.normalizeDvProfile
import app.cineark.tv.core.model.parseDvProfileFromText
import app.cineark.tv.core.settings.DolbyVisionCompatMode
import app.cineark.tv.feature.player.isDolbyVisionMimeType

private val DV_P7_CODEC_REGEX = Regex("""(?i)\b(dvhe|dvh1)\.0?7(?:\.(\d{1,2}))?\b""")

/** 判断 Media3 [Format] 是否为杜比视界视频轨（兼容厂商 DV MIME 别名）。 */
@OptIn(UnstableApi::class)
internal fun isDolbyVisionFormat(format: Format): Boolean =
    isDolbyVisionMimeType(format.sampleMimeType) ||
        extractDvProfileFromCodecs(format.codecs) != null

/** 统一解析杜比视界主 Profile（优先 codecs，其次服务端提示，再其次视频标签）。 */
internal fun resolveDvMajorProfile(
    codecs: String?,
    sourceDvProfileHint: String? = null,
    videoCodecLabel: String? = null,
): Int? {
    val codecMajor = extractDvProfileFromCodecs(codecs)?.substringBefore('.')?.toIntOrNull()
    if (codecMajor != null) return codecMajor
    val hintMajor = normalizeDvProfile(sourceDvProfileHint)?.substringBefore('.')?.toIntOrNull()
    if (hintMajor != null) return hintMajor
    return parseDvProfileFromText(videoCodecLabel)?.substringBefore('.')?.toIntOrNull()
}

/** 判断是否为杜比视界 Profile 5（单层 IPT-PQ-C2，无 HDR10 兼容基础层，禁止强降裸 HEVC 以免偏绿紫）。 */
internal fun isDolbyVisionProfile5(
    codecs: String?,
    sourceDvProfileHint: String? = null,
    videoCodecLabel: String? = null,
): Boolean = resolveDvMajorProfile(codecs, sourceDvProfileHint, videoCodecLabel) == 5

/** 判断是否为杜比视界 Profile 7（蓝光双层 EL+RPU，支持自动降级 P8.1 或 HDR10）。 */
internal fun isDolbyVisionProfile7(
    codecs: String?,
    sourceDvProfileHint: String? = null,
    videoCodecLabel: String? = null,
): Boolean = resolveDvMajorProfile(codecs, sourceDvProfileHint, videoCodecLabel) == 7

/** 判断杜比视界视频轨是否为 Profile 7。 */
@OptIn(UnstableApi::class)
internal fun isDolbyVisionProfile7(
    format: Format,
    sourceDvProfileHint: String? = null,
): Boolean = isDolbyVisionFormat(format) && isDolbyVisionProfile7(format.codecs, sourceDvProfileHint)

/** 除无基础层的 Profile 5 外，其余杜比视界（P7 / P8.1 等）均允许在解码异常时降级至 HDR10 基础层。 */
internal fun canFallbackDolbyVisionToHdr10(
    codecs: String?,
    sourceDvProfileHint: String? = null,
    videoCodecLabel: String? = null,
): Boolean = !isDolbyVisionProfile5(codecs, sourceDvProfileHint, videoCodecLabel)

/** 解析杜比视界基础层 MIME（dvav/dva1 -> AVC，dav1 -> AV1，其余 -> HEVC）。 */
internal fun resolveDvBaseLayerMimeType(codecs: String?): String {
    val lowered = codecs?.lowercase().orEmpty()
    return when {
        "dvav" in lowered || "dva1" in lowered -> MimeTypes.VIDEO_H264
        "dav1" in lowered -> MimeTypes.VIDEO_AV1
        else -> MimeTypes.VIDEO_H265
    }
}

/** 将 P7 codecs 字符串（如 `dvhe.07.06` / `dvh1.07.09`）改写为对应 P8.1（`dvhe.08.06` / `dvh1.08.09`）。 */
internal fun rewriteDvCodecsToP81(codecs: String?): String {
    val raw = codecs?.trim().orEmpty()
    if (raw.isEmpty()) return "dvhe.08.06"
    val match = DV_P7_CODEC_REGEX.find(raw) ?: return "dvhe.08.06"
    val prefix = match.groupValues[1].lowercase()
    val levelNum = match.groupValues[2].toIntOrNull()?.takeIf { it in 1..13 } ?: 6
    val levelStr = levelNum.toString().padStart(2, '0')
    return raw.replaceRange(match.range, "$prefix.08.$levelStr")
}

/** 将杜比视界 [Format] 剥离为标准基础层格式（清空 `codecs` 防止 Media3/盒子再次注入 DV Profile）。 */
@OptIn(UnstableApi::class)
internal fun stripFormatToDvBaseLayer(
    format: Format,
    targetMimeType: String = resolveDvBaseLayerMimeType(format.codecs),
): Format = format.buildUpon()
    .setSampleMimeType(targetMimeType)
    .setCodecs(null)
    .build()

/** 根据兼容模式、主动/被动降级标记与 `libdovi` 可用性，改写输入视频 [Format] 并返回实际路径。 */
@OptIn(UnstableApi::class)
internal fun rewriteFormatForDvCompat(
    format: Format,
    compatMode: DolbyVisionCompatMode,
    forceDvFallback: Boolean,
    libDoviAvailable: Boolean,
    sourceDvProfileHint: String? = null,
): Pair<Format, ActiveDvOutputPath> {
    if (!isDolbyVisionFormat(format)) return format to ActiveDvOutputPath.NATIVE
    // Profile 5 无兼容基础层，禁止剥离为普通 HEVC（避免偏绿紫）
    if (isDolbyVisionProfile5(format.codecs, sourceDvProfileHint)) {
        return format to ActiveDvOutputPath.NATIVE
    }
    if (forceDvFallback) {
        return stripFormatToDvBaseLayer(format) to ActiveDvOutputPath.FALLBACK_HDR10
    }
    if (!isDolbyVisionProfile7(format, sourceDvProfileHint)) {
        return format to ActiveDvOutputPath.NATIVE
    }
    return when (compatMode) {
        DolbyVisionCompatMode.NATIVE -> format to ActiveDvOutputPath.NATIVE
        DolbyVisionCompatMode.CONVERT_HDR10 -> {
            stripFormatToDvBaseLayer(format) to ActiveDvOutputPath.CONVERTED_HDR10
        }
        DolbyVisionCompatMode.CONVERT_P81 -> {
            if (libDoviAvailable) {
                val rewritten = format.buildUpon()
                    .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
                    .setCodecs(rewriteDvCodecsToP81(format.codecs))
                    .build()
                rewritten to ActiveDvOutputPath.CONVERTED_P81
            } else {
                stripFormatToDvBaseLayer(format) to ActiveDvOutputPath.FALLBACK_HDR10
            }
        }
    }
}
