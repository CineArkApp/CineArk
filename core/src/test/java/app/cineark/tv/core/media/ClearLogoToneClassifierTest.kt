package app.cineark.tv.core.media

import org.junit.Assert.assertEquals
import org.junit.Test

class ClearLogoToneClassifierTest {

    private fun solidArgb(a: Int, r: Int, g: Int, b: Int): Int =
        ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    @Test
    fun emptyOrFullyTransparentPixelsReturnNormal() {
        assertEquals(ClearLogoTone.NORMAL, classifyClearLogoTone(IntArray(0)))
        val transparent = IntArray(64) { solidArgb(0, 10, 10, 10) }
        assertEquals(ClearLogoTone.NORMAL, classifyClearLogoTone(transparent))
    }

    @Test
    fun brightWhiteAndColorfulBrightLogosStayNormal() {
        val whiteLogo = IntArray(64) { if (it < 32) 0 else solidArgb(255, 245, 245, 245) }
        assertEquals(ClearLogoTone.NORMAL, classifyClearLogoTone(whiteLogo))

        val brightPinkLogo = IntArray(64) { if (it < 24) 0 else solidArgb(255, 233, 75, 137) }
        assertEquals(ClearLogoTone.NORMAL, classifyClearLogoTone(brightPinkLogo))
    }

    @Test
    fun darkMonochromeCharcoalLogoRequestsWhiteTint() {
        // 类似《愚者之夜》黑灰低对比透明文字 Logo
        val darkCharcoal = IntArray(100) { idx ->
            when {
                idx < 60 -> 0
                idx % 2 == 0 -> solidArgb(255, 26, 26, 34)
                else -> solidArgb(220, 42, 42, 48)
            }
        }
        assertEquals(ClearLogoTone.TINT_WHITE, classifyClearLogoTone(darkCharcoal))
    }

    @Test
    fun darkSaturatedColorfulLogoFallsBackToTextTitle() {
        val darkCrimson = IntArray(64) { if (it < 32) 0 else solidArgb(255, 92, 10, 12) }
        assertEquals(ClearLogoTone.FALLBACK_TEXT, classifyClearLogoTone(darkCrimson))
    }

    @Test
    fun darkBackedLogoWithBrightTextRemainsNormal() {
        // 25% 亮白文字 + 75% 深黑描边/底衬 -> 存在足够亮字像素，禁止整块刷白
        val outlined = IntArray(100) { idx ->
            if (idx < 25) solidArgb(255, 250, 250, 250) else solidArgb(255, 10, 10, 10)
        }
        assertEquals(ClearLogoTone.NORMAL, classifyClearLogoTone(outlined))
    }
}
