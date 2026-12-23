package app.cineark.tv.core.ui.theme

import android.app.Application
import androidx.compose.ui.graphics.Color
import coil3.request.CachePolicy
import coil3.request.allowHardware
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ImagePaletteExtractorTest {

    @Before
    fun setUp() {
        ImagePaletteExtractor.clearCacheForTest()
    }

    @After
    fun tearDown() {
        ImagePaletteExtractor.clearCacheForTest()
    }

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

    @Test
    fun paletteCacheKeyAndPeekShareColorAcrossWidthAndTokenVariants() {
        val poster400 =
            "http://192.168.1.10:8096/emby/Items/m1/Images/Primary?api_key=tok1&tag=p1&maxWidth=400&quality=80"
        val poster640 =
            "https://emby.example.com/emby/Items/m1/Images/Primary?api_key=tok2&tag=p1&maxWidth=640&quality=85"
        val posterOriginal =
            "https://emby.example.com/Items/m1/Images/Primary?tag=p1"
        val posterDifferentTag =
            "https://emby.example.com/emby/Items/m1/Images/Primary?api_key=tok2&tag=p2&maxWidth=400&quality=80"

        assertEquals(ImagePaletteExtractor.cacheKey(poster400), ImagePaletteExtractor.cacheKey(poster640))
        assertEquals(ImagePaletteExtractor.cacheKey(poster400), ImagePaletteExtractor.cacheKey(posterOriginal))
        assertNotEquals(ImagePaletteExtractor.cacheKey(poster400), ImagePaletteExtractor.cacheKey(posterDifferentTag))

        val expectedArgb = 0xFFFF5555.toInt()
        ImagePaletteExtractor.putCachedColorForTest(poster400, expectedArgb)

        assertEquals(Color(expectedArgb), ImagePaletteExtractor.peekCachedColor(poster400))
        assertEquals(Color(expectedArgb), ImagePaletteExtractor.peekCachedColor(poster640))
        assertEquals(Color(expectedArgb), ImagePaletteExtractor.peekCachedColor(posterOriginal))
        assertNull(ImagePaletteExtractor.peekCachedColor(posterDifferentTag))
    }

    @Test
    fun paletteImageRequestDisablesNetworkAndKeepsLocalCachesEnabled() {
        val context = object : Application() {}
        val url = "http://192.168.1.10:8096/emby/Items/m1/Images/Primary?api_key=tok1&tag=p1&maxWidth=400&quality=80"
        val req = ImagePaletteExtractor.buildPaletteImageRequest(context, url)

        assertEquals(url, req.data)
        assertEquals(CachePolicy.DISABLED, req.networkCachePolicy)
        assertEquals(CachePolicy.ENABLED, req.memoryCachePolicy)
        assertEquals(CachePolicy.ENABLED, req.diskCachePolicy)
        assertFalse(req.allowHardware)
    }

    @Test
    fun extractOrCoalesceDeduplicatesConcurrentDecodesAndDoesNotCacheNull() = runBlocking {
        val url400 = "http://192.168.1.10:8096/emby/Items/m2/Images/Primary?api_key=tok1&tag=t2&maxWidth=400&quality=80"
        val url1920 = "https://emby.example.com/Items/m2/Images/Primary?tag=t2&maxWidth=1920&quality=85"
        val key = ImagePaletteExtractor.cacheKey(url400)!!
        assertEquals(key, ImagePaletteExtractor.cacheKey(url1920))

        // 首次缓存未命中返回 null 时不得污染缓存
        assertNull(ImagePaletteExtractor.extractOrCoalesce(key) { null })
        assertNull(ImagePaletteExtractor.peekCachedColor(url400))

        // 并发请求同一 paletteKey 时仅解码一次并写入共享缓存
        val calls = AtomicInteger(0)
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val expectedArgb = 0xFF3399FF.toInt()
        val results = List(4) {
            async {
                ImagePaletteExtractor.extractOrCoalesce(key) {
                    calls.incrementAndGet()
                    started.complete(Unit)
                    gate.await()
                    expectedArgb
                }
            }
        }
        started.await()
        repeat(4) { yield() }
        gate.complete(Unit)
        assertEquals(List(4) { expectedArgb }, results.awaitAll())
        assertEquals("同一 paletteKey 并发取色应合并为单次解码", 1, calls.get())
        assertEquals(Color(expectedArgb), ImagePaletteExtractor.peekCachedColor(url1920))
    }
}
