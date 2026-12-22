package app.cineark.tv.feature.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.DiskLruFileCache
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaChapter
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.TrickplayInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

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
    fun frameBytesAt(positionMs: Long): ByteArray? {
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
        return bytes.copyOfRange(start, end)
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
                val ts = readIntLE(bytes, entryOff).toLong() and 0xFFFFFFFFL
                val off = readIntLE(bytes, entryOff + 4)
                timestampsMs[i] = ts * multiplierMs
                offsets[i] = off
            }
            val endEntryOff = HEADER_SIZE + count * 8
            val sentinelEnd = readIntLE(bytes, endEntryOff + 4)
            offsets[count] = if (sentinelEnd > 0) sentinelEnd.coerceIn(0, bytes.size) else bytes.size
            return BifIndex(bytes = bytes, timestampsMs = timestampsMs, offsets = offsets)
        }

        private fun readIntLE(data: ByteArray, offset: Int): Int =
            (data[offset].toInt() and 0xFF) or
                ((data[offset + 1].toInt() and 0xFF) shl 8) or
                ((data[offset + 2].toInt() and 0xFF) shl 16) or
                ((data[offset + 3].toInt() and 0xFF) shl 24)
    }
}

/**
 * 播放器快进/快退缩略图预览会话（三级回退，零阻塞）：
 * 1. Jellyfin Trickplay 雪碧图（LRU 缓存最多 4 张瓦片）
 * 2. Emby `.bif` / Jellyscrub 兼容索引（懒加载一次，上限 16MB，404 静默降级）
 * 3. 服务器章节缩略图（Chapters[].ImageTag）
 */
class SeekThumbnailSession(
    private val server: MediaServer,
    private val item: LibraryItem,
    private val mediaSourceId: String?,
    private val http: OkHttpClient,
    private val bifCache: DiskLruFileCache? = null,
) {
    private val base = server.baseUrl.trimEnd('/')
    private val token = server.accessToken.orEmpty()
    private val isEmby = server.type == ServerType.EMBY

    private val trickplayEntry: Pair<String, TrickplayInfo>? = run {
        if (item.trickplay.isEmpty()) null
        else if (!mediaSourceId.isNullOrBlank() && item.trickplay.containsKey(mediaSourceId)) {
            mediaSourceId to item.trickplay.getValue(mediaSourceId)
        } else {
            item.trickplay.entries.firstOrNull()?.let { it.key to it.value }
        }
    }

    private val tileMutex = Mutex()
    private val tileCache = object : LinkedHashMap<Int, Bitmap>(6, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Bitmap>?): Boolean =
            size > MAX_CACHED_TILES
    }

    private val bifMutex = Mutex()
    @Volatile private var bifAttempted = false
    @Volatile private var bifIndex: BifIndex? = null

    private val chapterCache = ConcurrentHashMap<Int, ImageBitmap>()
    private val chapterMisses = ConcurrentHashMap.newKeySet<Int>()

    @Volatile private var released = false

    suspend fun thumbnailAt(positionMs: Long): ImageBitmap? = withContext(Dispatchers.IO) {
        if (released || token.isBlank()) return@withContext null

        // 1. Jellyfin Trickplay 雪碧图
        if (trickplayEntry != null) {
            loadTrickplayFrame(trickplayEntry.first, trickplayEntry.second, positionMs)?.let { return@withContext it }
        }

        // 2. Emby BIF（或 Jellyfin 兼容插件）
        loadBifFrame(positionMs)?.let { return@withContext it }

        // 3. 章节缩略图兜底
        loadChapterFrame(positionMs)
    }

    private suspend fun loadTrickplayFrame(
        srcId: String,
        info: TrickplayInfo,
        positionMs: Long,
    ): ImageBitmap? {
        val coord = info.tileCoordFor(positionMs) ?: return null
        val tileBitmap = tileMutex.withLock {
            tileCache[coord.tileIndex]?.takeIf { !it.isRecycled }
        } ?: run {
            val encSrc = URLEncoder.encode(srcId, "UTF-8")
            val encTok = URLEncoder.encode(token, "UTF-8")
            val prefix = if (isEmby) "$base/emby" else base
            val url = "$prefix/Videos/${item.id}/Trickplay/${info.width}/${coord.tileIndex}.jpg?mediaSourceId=$encSrc&api_key=$encTok"
            val fetched = fetchBitmap(url) ?: return null
            tileMutex.withLock { tileCache[coord.tileIndex] = fetched }
            fetched
        }
        return runCatching {
            val x = (coord.col * info.width).coerceIn(0, (tileBitmap.width - 1).coerceAtLeast(0))
            val y = (coord.row * info.height).coerceIn(0, (tileBitmap.height - 1).coerceAtLeast(0))
            val w = info.width.coerceAtMost(tileBitmap.width - x)
            val h = info.height.coerceAtMost(tileBitmap.height - y)
            if (w <= 0 || h <= 0) return null
            Bitmap.createBitmap(tileBitmap, x, y, w, h).asImageBitmap()
        }.getOrNull()
    }

    private suspend fun loadBifFrame(positionMs: Long): ImageBitmap? {
        if (!bifAttempted) {
            bifMutex.withLock {
                if (!bifAttempted && !released) {
                    bifAttempted = true
                    val cacheKey = "bif_v1|${server.id}|${item.id}|${mediaSourceId.orEmpty()}|w320"
                    val cachedBytes = bifCache?.get(cacheKey)
                    if (cachedBytes != null) {
                        val cachedParsed = BifIndex.parse(cachedBytes)
                        if (cachedParsed != null) {
                            bifIndex = cachedParsed
                            return@withLock
                        }
                    }
                    val encTok = URLEncoder.encode(token, "UTF-8")
                    val srcParam = mediaSourceId?.takeIf { it.isNotBlank() }?.let {
                        "&MediaSourceId=${URLEncoder.encode(it, "UTF-8")}"
                    }.orEmpty()
                    val candidateUrls = if (isEmby) {
                        listOf(
                            "$base/emby/Videos/${item.id}/index.bif?Width=320$srcParam&api_key=$encTok",
                            "$base/Videos/${item.id}/index.bif?Width=320$srcParam&api_key=$encTok",
                        )
                    } else {
                        listOf(
                            "$base/Videos/${item.id}/index.bif?Width=320$srcParam&api_key=$encTok",
                        )
                    }
                    for (url in candidateUrls) {
                        val bytes = fetchBytesCapped(url, MAX_BIF_BYTES) ?: continue
                        val parsed = BifIndex.parse(bytes) ?: continue
                        bifIndex = parsed
                        bifCache?.put(cacheKey, bytes, CachePolicy.BIF_TTL_MS)
                        break
                    }
                }
            }
        }
        val idx = bifIndex ?: return null
        val jpeg = idx.frameBytesAt(positionMs) ?: return null
        return runCatching {
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)?.asImageBitmap()
        }.getOrNull()
    }

    private fun loadChapterFrame(positionMs: Long): ImageBitmap? {
        val (chIdx, tag) = findChapterImageIndex(item.chapters, positionMs) ?: return null
        chapterCache[chIdx]?.let { return it }
        if (chapterMisses.contains(chIdx)) return null
        val prefix = if (isEmby) "$base/emby" else base
        val encTag = URLEncoder.encode(tag, "UTF-8")
        val encTok = URLEncoder.encode(token, "UTF-8")
        val url = "$prefix/Items/${item.id}/Images/Chapter/$chIdx?maxWidth=320&tag=$encTag&api_key=$encTok"
        val bmp = fetchBitmap(url)?.asImageBitmap()
        if (bmp != null) {
            chapterCache[chIdx] = bmp
        } else {
            chapterMisses.add(chIdx)
        }
        return bmp
    }

    private fun fetchBitmap(url: String): Bitmap? = runCatching {
        val req = Request.Builder().url(url).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val bytes = resp.body?.bytes() ?: return@use null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
    }.getOrNull()

    private fun fetchBytesCapped(url: String, maxBytes: Int): ByteArray? = runCatching {
        val req = Request.Builder().url(url).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val cl = resp.body?.contentLength() ?: -1L
            if (cl > maxBytes) return@use null
            val stream = resp.body?.byteStream() ?: return@use null
            val buf = ByteArray(16 * 1024)
            val out = java.io.ByteArrayOutputStream()
            var total = 0
            while (true) {
                val n = stream.read(buf)
                if (n <= 0) break
                total += n
                if (total > maxBytes) return@use null
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    }.getOrNull()

    fun release() {
        released = true
        bifIndex = null
        tileCache.clear()
        chapterCache.clear()
        chapterMisses.clear()
    }

    companion object {
        private const val MAX_CACHED_TILES = 4
        private const val MAX_BIF_BYTES = 16 * 1024 * 1024
    }
}
