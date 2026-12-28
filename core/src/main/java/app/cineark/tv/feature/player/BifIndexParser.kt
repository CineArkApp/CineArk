package app.cineark.tv.feature.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.cineark.tv.feature.server.MediaChapter
import app.cineark.tv.feature.server.TrickplayInfo
import okhttp3.ResponseBody

internal fun ResponseBody.readPreviewBytes(limit: Int): ByteArray? {
    val length = contentLength()
    if (length > limit) return null
    val source = source()
    if (length >= 0) {
        val bytes = ByteArray(length.toInt())
        source.readFully(bytes)
        return bytes.takeIf { source.exhausted() }
    }
    if (source.request(limit + 1L)) return null
    return source.readByteArray()
}

internal sealed interface BifFrameDecodeResult {
    data class Ok(val bitmap: ImageBitmap) : BifFrameDecodeResult
    data object Corrupt : BifFrameDecodeResult
    data object Unavailable : BifFrameDecodeResult
}

internal const val UNSET_DECODE_DIM = -2

internal fun decodeBifFrameDefault(bytes: ByteArray, offset: Int, length: Int, maxPixels: Long): BifFrameDecodeResult {
    val bounds = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
        outWidth = UNSET_DECODE_DIM
        outHeight = UNSET_DECODE_DIM
    }
    BitmapFactory.decodeByteArray(bytes, offset, length, bounds)
    // 纯 JVM 单测（unitTests.isReturnDefaultValues = true）下 Android Stub 不写入 bounds。
    if (bounds.outWidth == UNSET_DECODE_DIM && bounds.outHeight == UNSET_DECODE_DIM) {
        return BifFrameDecodeResult.Unavailable
    }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        return BifFrameDecodeResult.Corrupt
    }
    if (bounds.outWidth.toLong() * bounds.outHeight > maxPixels) {
        return BifFrameDecodeResult.Unavailable
    }
    val bmp = BitmapFactory.decodeByteArray(bytes, offset, length)
        ?: return BifFrameDecodeResult.Corrupt
    return BifFrameDecodeResult.Ok(bmp.asImageBitmap())
}

internal fun decodePreview(bytes: ByteArray, offset: Int, length: Int, maxPixels: Long): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, offset, length, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0 ||
        bounds.outWidth.toLong() * bounds.outHeight > maxPixels) return null
    return BitmapFactory.decodeByteArray(bytes, offset, length)
}

/** Trickplay 雪碧图瓦片坐标（纯逻辑，可单测）。 */
internal data class TrickplayTileCoord(
    val tileIndex: Int,
    val col: Int,
    val row: Int,
)

/** 根据播放时间戳计算 Jellyfin Trickplay 雪碧图瓦片编号与格子行列。 */
internal fun TrickplayInfo.tileCoordFor(positionMs: Long): TrickplayTileCoord? {
    if (width <= 0 || height <= 0 || tileWidth <= 0 || tileHeight <= 0 || thumbnailCount <= 0 || intervalMs <= 0) {
        return null
    }
    val frameIdx = (positionMs.coerceAtLeast(0L) / intervalMs.toLong()).toInt()
        .coerceIn(0, thumbnailCount - 1)
    val framesPerTile = tileWidth * tileHeight
    if (framesPerTile <= 0) return null
    val tileIndex = frameIdx / framesPerTile
    val inTile = frameIdx % framesPerTile
    val col = inTile % tileWidth
    val row = inTile / tileWidth
    return TrickplayTileCoord(tileIndex = tileIndex, col = col, row = row)
}

/** 根据播放位置定位最近的带图章节索引与 imageTag（供服务器未生成 Trickplay/BIF 时兜底预览）。 */
internal fun findChapterImageIndex(chapters: List<MediaChapter>, positionMs: Long): Pair<Int, String>? {
    if (chapters.isEmpty()) return null
    val target = positionMs.coerceAtLeast(0L)
    var bestIdx = -1
    var bestTag: String? = null
    for ((idx, ch) in chapters.withIndex()) {
        val tag = ch.imageTag?.takeIf { it.isNotBlank() } ?: continue
        if (ch.startMs <= target) {
            bestIdx = idx
            bestTag = tag
        } else {
            break
        }
    }
    if (bestIdx < 0) {
        val firstWithImg = chapters.withIndex().firstOrNull { !it.value.imageTag.isNullOrBlank() } ?: return null
        return firstWithImg.index to firstWithImg.value.imageTag!!
    }
    return bestIdx to bestTag!!
}

/**
 * Roku / Emby 标准 `.bif`（Base Index Frame）二进制索引解析器（纯 JVM，可单元测试）。
 *
 * 格式规范：
 * - Bytes 0..7: 魔数 `89 42 49 46 0D 0A 1A 0A`
 * - Bytes 8..11: 小端 version (int32)
 * - Bytes 12..15: 小端 imageCount (int32)
 * - Bytes 16..19: 小端 timestampMultiplierMs (int32，0 表示默认 1000ms)
 * - Bytes 64..: (imageCount + 1) 条 8 字节索引记录，每条 [timestamp: uint32 LE, offset: uint32 LE]
 */
internal class BifIndex private constructor(
    private val bytes: ByteArray,
    private val timestampsMs: LongArray,
    private val offsets: IntArray,
) {
    val frameCount: Int get() = timestampsMs.size

    /** 二分定位最接近 [positionMs] 且不超过它的关键帧 JPEG 字节段。 */
    fun frameBytesAt(positionMs: Long): ByteArray? = withFrame(positionMs) { data, start, length ->
        data.copyOfRange(start, start + length)
    }

    fun <T> withFrame(positionMs: Long, decode: (ByteArray, Int, Int) -> T?): T? {
        if (timestampsMs.isEmpty()) return null
        val target = positionMs.coerceAtLeast(0L)
        var lo = 0
        var hi = timestampsMs.size - 1
        var best = 0
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (timestampsMs[mid] <= target) {
                best = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        val start = offsets[best]
        val end = offsets[best + 1]
        if (start < 0 || end <= start || end > bytes.size) return null
        return decode(bytes, start, end - start)
    }

    companion object {
        private val MAGIC = byteArrayOf(
            0x89.toByte(), 0x42, 0x49, 0x46, 0x0D, 0x0A, 0x1A, 0x0A,
        )
        private const val HEADER_SIZE = 64

        fun parse(bytes: ByteArray): BifIndex? {
            if (bytes.size < HEADER_SIZE + 16) return null
            for (i in MAGIC.indices) {
                if (bytes[i] != MAGIC[i]) return null
            }
            val count = readIntLE(bytes, 12)
            if (count <= 0 || count > 100_000) return null
            val rawMultiplier = readIntLE(bytes, 16)
            val multiplierMs = if (rawMultiplier > 0) rawMultiplier.toLong() else 1000L
            val indexTableEnd = HEADER_SIZE + (count + 1) * 8
            if (indexTableEnd > bytes.size) return null

            val timestampsMs = LongArray(count)
            val offsets = IntArray(count + 1)
            for (i in 0 until count) {
                val entryOff = HEADER_SIZE + i * 8
                val rawTs = readIntLE(bytes, entryOff).toLong() and 0xFFFFFFFFL
                if (rawTs == 0xFFFFFFFFL) return null
                val tsMs = rawTs * multiplierMs
                if (tsMs < 0L || (i > 0 && tsMs < timestampsMs[i - 1])) return null
                val off = readIntLE(bytes, entryOff + 4)
                if (off < indexTableEnd || off >= bytes.size) return null
                if (i > 0 && off <= offsets[i - 1]) return null
                timestampsMs[i] = tsMs
                offsets[i] = off
            }
            val endEntryOff = HEADER_SIZE + count * 8
            val sentinelEnd = readIntLE(bytes, endEntryOff + 4)
            val endOffset = if (sentinelEnd == 0) bytes.size else sentinelEnd
            if (endOffset <= offsets[count - 1] || endOffset > bytes.size) return null
            offsets[count] = endOffset
            return BifIndex(bytes = bytes, timestampsMs = timestampsMs, offsets = offsets)
        }

        private fun readIntLE(data: ByteArray, offset: Int): Int =
            (data[offset].toInt() and 0xFF) or
                ((data[offset + 1].toInt() and 0xFF) shl 8) or
                ((data[offset + 2].toInt() and 0xFF) shl 16) or
                ((data[offset + 3].toInt() and 0xFF) shl 24)
    }
}

