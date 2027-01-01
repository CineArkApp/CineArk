package app.cineark.tv.feature.details

import android.graphics.Bitmap
import android.os.Build
import androidx.core.graphics.scale
import app.cineark.tv.core.data.cache.BoundedLruMap
import app.cineark.tv.core.data.cache.MediaImageCacheKey
import app.cineark.tv.core.media.ClearLogoTone
import app.cineark.tv.core.media.classifyClearLogoTone
import coil3.BitmapImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * TV 端透明 ClearLogo 亮度/色度分析缓存（后台线程降采样至 <=48px，不阻塞主线程）。
 */
internal object ClearLogoToneCache {

    private const val MAX_SAMPLE_SIDE = 48
    private const val CACHE_SIZE = 128

    private val toneCache = BoundedLruMap<String, ClearLogoTone>(CACHE_SIZE)

    fun peek(logoUrl: String?): ClearLogoTone? {
        val key = MediaImageCacheKey.paletteKey(logoUrl) ?: return null
        return toneCache[key]
    }

    suspend fun analyzeFromCoilImage(logoUrl: String?, image: coil3.Image): ClearLogoTone {
        val key = MediaImageCacheKey.paletteKey(logoUrl) ?: return ClearLogoTone.NORMAL
        toneCache[key]?.let { return it }
        val bmp = (image as? BitmapImage)?.bitmap ?: return ClearLogoTone.NORMAL
        if (bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) return ClearLogoTone.NORMAL
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bmp.config == Bitmap.Config.HARDWARE) {
            return ClearLogoTone.NORMAL
        }
        val tone = withContext(Dispatchers.Default) {
            runCatching { classifyBitmap(bmp) }.getOrDefault(ClearLogoTone.NORMAL)
        }
        toneCache.put(key, tone)
        return tone
    }

    private fun classifyBitmap(bitmap: Bitmap): ClearLogoTone {
        val maxDim = max(bitmap.width, bitmap.height)
        val scaled = if (maxDim > MAX_SAMPLE_SIDE) {
            val scaleFactor = MAX_SAMPLE_SIDE.toFloat() / maxDim.toFloat()
            val targetW = (bitmap.width * scaleFactor).roundToInt().coerceAtLeast(1)
            val targetH = (bitmap.height * scaleFactor).roundToInt().coerceAtLeast(1)
            bitmap.scale(targetW, targetH, filter = true)
        } else {
            bitmap
        }
        val pixels = IntArray(scaled.width * scaled.height)
        scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
        if (scaled !== bitmap) scaled.recycle()
        return classifyClearLogoTone(pixels)
    }
}
