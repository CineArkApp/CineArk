package app.cineark.tv.core.media

import kotlin.math.max
import kotlin.math.min

/**
 * 透明背景 ClearLogo 在深色影院画布上的可读性分类。
 */
enum class ClearLogoTone {
    /** 原图在深底上可读，直接渲染。 */
    NORMAL,

    /** 暗色低饱和单色透明图（如黑灰文字），应用纯白 SrcIn 着色。 */
    TINT_WHITE,

    /** 极暗高饱和彩色图（纯白着色会丢细节），回退白色文本标题。 */
    FALLBACK_TEXT,
}

private const val MIN_OPAQUE_ALPHA = 24
private const val DARK_AVG_LUMINANCE_THRESHOLD = 0.28f
private const val BRIGHT_PIXEL_LUMINANCE = 0.55f
private const val BRIGHT_PIXEL_RATIO_GUARD = 0.18f
private const val CHROMA_DELTA_THRESHOLD = 0.12f
private const val CHROMA_SAT_THRESHOLD = 0.25f
private const val COLORFUL_RATIO_THRESHOLD = 0.22f

/**
 * 纯 Kotlin 透明 Logo 亮度与色度采样算法（无 Android Framework 依赖，支持 JVM 单测）。
 *
 * - 跳过 `alpha <= 24` 的透明像素；全透明或空像素安全返回 [ClearLogoTone.NORMAL]。
 * - 若平均感知亮度 `>= 0.28` 或存在 `>= 18%` 的高亮描边/亮字像素，判定原图已可读（[ClearLogoTone.NORMAL]）。
 * - 其余暗图按高饱和像素占比区分：低饱和暗灰/纯黑字返回 [ClearLogoTone.TINT_WHITE]，暗彩图返回 [ClearLogoTone.FALLBACK_TEXT]。
 */
fun classifyClearLogoTone(pixels: IntArray): ClearLogoTone {
    if (pixels.isEmpty()) return ClearLogoTone.NORMAL
    var opaqueCount = 0
    var brightCount = 0
    var colorfulCount = 0
    var luminanceSum = 0.0

    for (argb in pixels) {
        val a = (argb ushr 24) and 0xFF
        if (a <= MIN_OPAQUE_ALPHA) continue
        opaqueCount++

        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF

        val lum = (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255f
        luminanceSum += lum.toDouble()
        if (lum >= BRIGHT_PIXEL_LUMINANCE) {
            brightCount++
        }

        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        if (maxC > 0) {
            val delta = (maxC - minC) / 255f
            val sat = (maxC - minC).toFloat() / maxC.toFloat()
            if (delta >= CHROMA_DELTA_THRESHOLD && sat >= CHROMA_SAT_THRESHOLD) {
                colorfulCount++
            }
        }
    }

    if (opaqueCount == 0) return ClearLogoTone.NORMAL

    val avgLum = (luminanceSum / opaqueCount.toDouble()).toFloat()
    val brightRatio = brightCount.toFloat() / opaqueCount.toFloat()
    if (avgLum >= DARK_AVG_LUMINANCE_THRESHOLD || brightRatio >= BRIGHT_PIXEL_RATIO_GUARD) {
        return ClearLogoTone.NORMAL
    }

    val colorfulRatio = colorfulCount.toFloat() / opaqueCount.toFloat()
    return if (colorfulRatio < COLORFUL_RATIO_THRESHOLD) {
        ClearLogoTone.TINT_WHITE
    } else {
        ClearLogoTone.FALLBACK_TEXT
    }
}
