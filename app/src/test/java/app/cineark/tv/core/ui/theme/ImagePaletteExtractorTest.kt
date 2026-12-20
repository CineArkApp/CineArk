package app.cineark.tv.core.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImagePaletteExtractorTest {

    @Test
    fun vibrantRedPixelsProduceBrightRedGlow() {
        val pixels = IntArray(48 * 48) { idx ->
            if (idx % 5 == 0) 0xFF101010.toInt() else 0xFFD82424.toInt()
        }
        val glow = ImagePaletteExtractor.extractGlowColorFromPixels(pixels)
        val r = (glow ushr 16) and 0xFF
        val g = (glow ushr 8) and 0xFF
        val b = glow and 0xFF
        assertTrue("主色应偏红: r=$r g=$g b=$b", r > 220 && g < 120 && b < 120)
    }

    @Test
    fun vibrantBluePixelsProduceBrightBlueGlow() {
        val pixels = IntArray(48 * 48) { 0xFF1D62C8.toInt() }
        val glow = ImagePaletteExtractor.extractGlowColorFromPixels(pixels)
        val r = (glow ushr 16) and 0xFF
        val g = (glow ushr 8) and 0xFF
        val b = glow and 0xFF
        assertTrue("主色应偏蓝: r=$r g=$g b=$b", b > 220 && r < 140)
    }

    @Test
    fun monochromeAndTransparentPixelsFallBackToSlate() {
        val grayPixels = IntArray(48 * 48) { idx ->
            when (idx % 3) {
                0 -> 0xFF202020.toInt()
                1 -> 0xFF888888.toInt()
                else -> 0xFFE5E5E5.toInt()
            }
        }
        assertEquals(ImagePaletteExtractor.FALLBACK_GLOW_ARGB, ImagePaletteExtractor.extractGlowColorFromPixels(grayPixels))

        val transparentPixels = IntArray(64) { 0x05FF0000 }
        assertEquals(ImagePaletteExtractor.FALLBACK_GLOW_ARGB, ImagePaletteExtractor.extractGlowColorFromPixels(transparentPixels))
        assertEquals(ImagePaletteExtractor.FALLBACK_GLOW_ARGB, ImagePaletteExtractor.extractGlowColorFromPixels(IntArray(0)))
    }

    @Test
    fun emojiUriPeekReturnsVibrantGlowImmediately() {
        val color = ImagePaletteExtractor.peekCachedColor("cineark-emoji://avatar?character=%F0%9F%98%8E&color=${0xFFF5A623L}")
        assertNotNull(color)
        assertNull(ImagePaletteExtractor.peekCachedColor(null))
        assertNull(ImagePaletteExtractor.peekCachedColor(""))
    }

    @Test
    fun deriveAmbientBackdropPreservesHueAndMutesForDarkCanvas() {
        val redAmbient = ImagePaletteExtractor.deriveAmbientBackdropArgb(0xFFFF3333.toInt())
        val rr = (redAmbient ushr 16) and 0xFF
        val rg = (redAmbient ushr 8) and 0xFF
        val rb = redAmbient and 0xFF
        assertTrue("红色氛围底应保持红相且明度受控: r=$rr g=$rg b=$rb", rr > rg && rr > rb && rr in 120..180)

        val blueAmbient = ImagePaletteExtractor.deriveAmbientBackdropArgb(0xFF2B66FF.toInt())
        val br = (blueAmbient ushr 16) and 0xFF
        val bg = (blueAmbient ushr 8) and 0xFF
        val bb = blueAmbient and 0xFF
        assertTrue("蓝色氛围底应保持蓝相且明度受控: r=$br g=$bg b=$bb", bb > br && bb > bg && bb in 120..180)

        assertEquals(
            ImagePaletteExtractor.DEFAULT_AMBIENT_BACKDROP_ARGB,
            ImagePaletteExtractor.deriveAmbientBackdropArgb(0xFF707070.toInt()),
        )
    }

    @Test
    fun extractGlowColorHandlesLargeSampleGridWithDominantColor() {
        // 48x48 = 2304 像素：大面积深琥珀橙 + 少量灰白噪点，验证无装箱开放寻址哈希表稳定命中主色相。
        val pixels = IntArray(48 * 48) { idx ->
            when {
                idx % 7 == 0 -> 0xFF909090.toInt()
                idx % 11 == 0 -> 0xFF202020.toInt()
                else -> 0xFF1E88E5.toInt()
            }
        }
        val glow = ImagePaletteExtractor.extractGlowColorFromPixels(pixels)
        val r = (glow ushr 16) and 0xFF
        val g = (glow ushr 8) and 0xFF
        val b = glow and 0xFF
        assertTrue("应命中蓝色主色相: r=$r g=$g b=$b", b > r && b > g)
    }
}
