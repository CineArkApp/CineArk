package app.cineark.tv.core.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.scale
import app.cineark.tv.core.auth.model.AccountAvatarPresets
import app.cineark.tv.core.data.cache.BoundedLruMap
import app.cineark.tv.core.data.cache.MediaImageCacheKey
import coil3.BitmapImage
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * 封面主色取色器（基于 HSV 量化提取环境光晕主色）。
 *
 * - 将图片缩放到 48×48，按 5-bit RGB 桶统计像素分布并转为 HSV。
 * - 按 `hypot(0.67 - S, 1.0 - V) / count` 选择最具表现力的主色；若饱和度低于 0.25（黑白灰海报），回退冷灰蓝 `#80868B`。
 * - 固定将饱和度归一化到 0.67、明度归一化到 1.0，使深色背景上的环绕光晕明亮通透不发灰脏。
 * - 缓存键通过 [MediaImageCacheKey.paletteKey] 剥离 token 与尺寸/画质参数，跨宽度共享同一光晕色；
 *   取色请求禁用网络（仅命中 Coil 本地内存/磁盘缓存）并合并并发在途解码。
 * - 纯像素算法 `extractGlowColorFromPixels` 不依赖 Android Framework，可直接跑 JVM 单测。
 */
object ImagePaletteExtractor {

    const val FALLBACK_GLOW_ARGB: Int = 0xFF80868B.toInt()
    const val DEFAULT_AMBIENT_BACKDROP_ARGB: Int = 0xFF283A5E.toInt()
    private const val SAMPLE_SIDE = 48
    private const val CACHE_SIZE = 256

    private val colorCache = BoundedLruMap<String, Int>(CACHE_SIZE)
    private val inFlight = ConcurrentHashMap<String, Deferred<Int?>>()
    private val extractScope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(2))

    internal fun cacheKey(imageUrl: String?): String? =
        MediaImageCacheKey.paletteKey(imageUrl)

    internal fun buildPaletteImageRequest(context: Context, imageUrl: String): ImageRequest =
        ImageRequest.Builder(context)
            .data(imageUrl.trim())
            .size(64, 64)
            .allowHardware(false)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .networkCachePolicy(CachePolicy.DISABLED)
            .build()

    internal fun putCachedColorForTest(imageUrl: String?, argb: Int) {
        val key = cacheKey(imageUrl) ?: return
        colorCache.put(key, argb)
    }

    internal fun clearCacheForTest() {
        colorCache.clear()
        inFlight.clear()
    }

    fun peekCachedColor(imageUrl: String?): Color? {
        val key = cacheKey(imageUrl) ?: return null
        AccountAvatarPresets.parseEmojiAvatarUri(key)?.let { (_, argb) ->
            return Color(deriveGlowFromArgb(argb))
        }
        val cached = colorCache[key] ?: return null
        return Color(cached)
    }

    /** 图片加载完成后仅对软件位图后台提取主色入缓存，避免 HARDWARE 位图显存回读阻塞 TV GPU。 */
    fun cacheFromCoilImageAsync(imageUrl: String?, image: coil3.Image) {
        val key = cacheKey(imageUrl) ?: return
        if (colorCache[key] != null) return
        val bmp = (image as? BitmapImage)?.bitmap ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bmp.config == Bitmap.Config.HARDWARE) {
            return
        }
        val created = CompletableDeferred<Int?>()
        if (inFlight.putIfAbsent(key, created) != null) return
        colorCache[key]?.let { cached ->
            inFlight.remove(key, created)
            created.complete(cached)
            return
        }
        extractScope.launch {
            var extracted: Int? = null
            try {
                extracted = runCatching { extractGlowColorFromBitmap(bmp) }.getOrNull()
                if (extracted != null) colorCache.put(key, extracted)
            } finally {
                inFlight.remove(key, created)
                created.complete(extracted)
            }
        }
    }

    internal suspend fun extractOrCoalesce(
        key: String,
        loader: suspend () -> Int?,
    ): Int? {
        while (true) {
            colorCache[key]?.let { return it }
            val existing = inFlight[key]
            if (existing != null) {
                return existing.await()
            }
            val created = CompletableDeferred<Int?>()
            if (inFlight.putIfAbsent(key, created) != null) {
                continue
            }
            colorCache[key]?.let { cached ->
                inFlight.remove(key, created)
                created.complete(cached)
                return cached
            }
            extractScope.launch {
                var extracted: Int? = null
                try {
                    extracted = loader()
                    if (extracted != null) colorCache.put(key, extracted)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    extracted = null
                } finally {
                    inFlight.remove(key, created)
                    created.complete(extracted)
                }
            }
            return created.await()
        }
    }

    suspend fun extractGlowColor(context: Context, imageUrl: String?): Color? {
        val rawUrl = imageUrl?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val key = cacheKey(rawUrl) ?: return null
        AccountAvatarPresets.parseEmojiAvatarUri(rawUrl)?.let { (_, argb) ->
            val glow = deriveGlowFromArgb(argb)
            colorCache.put(key, glow)
            return Color(glow)
        }
        colorCache[key]?.let { return Color(it) }
        val appContext = context.applicationContext ?: context
        val extracted = extractOrCoalesce(key) {
            val req = buildPaletteImageRequest(appContext, rawUrl)
            val result = SingletonImageLoader.get(appContext).execute(req)
            if (result !is SuccessResult) return@extractOrCoalesce null
            val bmp = result.image.toBitmap()
            extractGlowColorFromBitmap(bmp)
        } ?: return null
        return Color(extracted)
    }

    fun extractGlowColorFromBitmap(bitmap: Bitmap): Int {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return FALLBACK_GLOW_ARGB
        }
        val soft = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return FALLBACK_GLOW_ARGB
        } else {
            bitmap
        }
        val scaled = if (soft.width == SAMPLE_SIDE && soft.height == SAMPLE_SIDE) {
            soft
        } else {
            soft.scale(SAMPLE_SIDE, SAMPLE_SIDE, filter = true)
        }
        val pixels = IntArray(scaled.width * scaled.height)
        scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
        if (scaled !== soft && scaled !== bitmap) scaled.recycle()
        if (soft !== bitmap) soft.recycle()
        return extractGlowColorFromPixels(pixels)
    }

    /** 纯 Kotlin 主色提取算法（原生开放寻址哈希表，零装箱分配，支持 JVM 单元测试）。 */
    fun extractGlowColorFromPixels(pixels: IntArray): Int {
        if (pixels.isEmpty()) return FALLBACK_GLOW_ARGB
        var cap = 64
        val maxCap = 16_384
        val targetCap = (pixels.size * 2).coerceAtMost(maxCap)
        while (cap < targetCap) cap = cap shl 1
        val mask = cap - 1
        val keys = IntArray(cap) { -1 }
        val counts = IntArray(cap)
        val sumR = LongArray(cap)
        val sumG = LongArray(cap)
        val sumB = LongArray(cap)
        var nonEmpty = 0

        for (argb in pixels) {
            val a = (argb ushr 24) and 0xFF
            if (a <= 24) continue
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            val key = ((r shr 3) shl 10) or ((g shr 3) shl 5) or (b shr 3)
            var idx = (key * 0x9E3779B1.toInt()) and mask
            while (true) {
                val existing = keys[idx]
                if (existing == key) {
                    counts[idx]++
                    sumR[idx] += r.toLong()
                    sumG[idx] += g.toLong()
                    sumB[idx] += b.toLong()
                    break
                }
                if (existing == -1) {
                    keys[idx] = key
                    counts[idx] = 1
                    sumR[idx] = r.toLong()
                    sumG[idx] = g.toLong()
                    sumB[idx] = b.toLong()
                    nonEmpty++
                    break
                }
                idx = (idx + 1) and mask
            }
        }
        if (nonEmpty == 0) return FALLBACK_GLOW_ARGB

        var bestScore = Float.MAX_VALUE
        var bestH = 0f
        var bestS = 0f
        val hsv = FloatArray(3)
        for (i in 0 until cap) {
            val count = counts[i]
            if (count <= 0) continue
            val avgR = (sumR[i] / count).toInt().coerceIn(0, 255)
            val avgG = (sumG[i] / count).toInt().coerceIn(0, 255)
            val avgB = (sumB[i] / count).toInt().coerceIn(0, 255)
            rgbToHsv(avgR, avgG, avgB, hsv)
            val score = hypot(0.67f - hsv[1], 1.0f - hsv[2]) / count.toFloat()
            if (score < bestScore) {
                bestScore = score
                bestH = hsv[0]
                bestS = hsv[1]
            }
        }
        if (bestScore == Float.MAX_VALUE || bestS < 0.25f) {
            return FALLBACK_GLOW_ARGB
        }
        val quantizedHue = (Math.rint(bestH * 100.0) / 100.0).toFloat()
        return hsvToRgb(quantizedHue, 0.67f, 1.0f)
    }

    /** 由焦点卡片主色派生第二屏流体环境光晕底色（保留色相、压低饱和度与明度以适配深色影院画布）。 */
    fun deriveAmbientBackdropArgb(glowArgb: Int): Int {
        val hsv = FloatArray(3)
        rgbToHsv((glowArgb ushr 16) and 0xFF, (glowArgb ushr 8) and 0xFF, glowArgb and 0xFF, hsv)
        if (hsv[1] < 0.14f) return DEFAULT_AMBIENT_BACKDROP_ARGB
        val sat = min(0.56f, max(0.32f, hsv[1] * 0.78f))
        return hsvToRgb(hsv[0], sat, 0.62f)
    }

    fun deriveAmbientBackdropColor(glowColor: Color?): Color =
        Color(glowColor?.let { deriveAmbientBackdropArgb(it.toArgb()) } ?: DEFAULT_AMBIENT_BACKDROP_ARGB)

    internal fun deriveGlowFromArgb(argb: Int): Int {
        val hsv = FloatArray(3)
        rgbToHsv((argb ushr 16) and 0xFF, (argb ushr 8) and 0xFF, argb and 0xFF, hsv)
        if (hsv[1] < 0.20f) return FALLBACK_GLOW_ARGB
        return hsvToRgb(hsv[0], max(0.55f, min(0.75f, hsv[1])), 1.0f)
    }

    internal fun rgbToHsv(r: Int, g: Int, b: Int, out: FloatArray) {
        val rf = r / 255f
        val gf = g / 255f
        val bf = b / 255f
        val cMax = max(rf, max(gf, bf))
        val cMin = min(rf, min(gf, bf))
        val delta = cMax - cMin
        var h = 0f
        if (delta > 1e-6f) {
            h = when (cMax) {
                rf -> 60f * (((gf - bf) / delta) % 6f)
                gf -> 60f * (((bf - rf) / delta) + 2f)
                else -> 60f * (((rf - gf) / delta) + 4f)
            }
            if (h < 0f) h += 360f
        }
        val s = if (cMax > 1e-6f) delta / cMax else 0f
        out[0] = h
        out[1] = s
        out[2] = cMax
    }

    internal fun hsvToRgb(h: Float, s: Float, v: Float): Int {
        val hh = ((h % 360f) + 360f) % 360f
        val c = v * s
        val x = c * (1f - kotlin.math.abs((hh / 60f) % 2f - 1f))
        val m = v - c
        val (rf, gf, bf) = when {
            hh < 60f -> Triple(c, x, 0f)
            hh < 120f -> Triple(x, c, 0f)
            hh < 180f -> Triple(0f, c, x)
            hh < 240f -> Triple(0f, x, c)
            hh < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val r = ((rf + m) * 255f).toInt().coerceIn(0, 255)
        val g = ((gf + m) * 255f).toInt().coerceIn(0, 255)
        val b = ((bf + m) * 255f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
