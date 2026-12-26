package app.cineark.tv.feature.player.dv

import androidx.annotation.OptIn
import app.cineark.tv.core.settings.DolbyVisionCompatMode
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import app.cineark.tv.core.model.extractDvProfileFromCodecs
import app.cineark.tv.core.model.normalizeDvProfile

private val DV_P7_CODEC_REGEX = Regex("""(?i)\b(dvhe|dvh1)\.0?7(?:\.(\d{1,2}))?\b""")

/** 判断 Media3 [Format] 是否为杜比视界视频轨。 */
@OptIn(UnstableApi::class)
internal fun isDolbyVisionFormat(format: Format): Boolean =
    MimeTypes.VIDEO_DOLBY_VISION.equals(format.sampleMimeType, ignoreCase = true) ||
        extractDvProfileFromCodecs(format.codecs) != null

/** 判断杜比视界视频轨是否为 Profile 7（优先解析 codecs，否则回退服务端 Profile 提示）。 */
@OptIn(UnstableApi::class)
internal fun isDolbyVisionProfile7(
    format: Format,
    sourceDvProfileHint: String? = null,
): Boolean {
    if (!isDolbyVisionFormat(format)) return false
    val codecProfile = extractDvProfileFromCodecs(format.codecs)
    if (codecProfile != null) return codecProfile == "7"
    val hintMajor = normalizeDvProfile(sourceDvProfileHint)?.substringBefore('.')
    return hintMajor == "7"
}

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
