package app.cineark.tv.feature.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.cache.BoundedLruMap
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.DiskLruFileCache
import app.cineark.tv.core.data.net.PreviewRequest
import app.cineark.tv.core.data.net.execute
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaChapter
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.TrickplayInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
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

private const val UNSET_DECODE_DIM = -2

private fun decodeBifFrameDefault(bytes: ByteArray, offset: Int, length: Int, maxPixels: Long): BifFrameDecodeResult {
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

private fun decodePreview(bytes: ByteArray, offset: Int, length: Int, maxPixels: Long): Bitmap? {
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

/**
 * 播放器快进/快退缩略图预览会话（三级回退，零阻塞）：
 * 1. Jellyfin Trickplay 雪碧图（LRU 缓存最多 4 张瓦片）
 * 2. Emby `.bif` / Jellyscrub 兼容索引（懒加载一次，上限 16MB，404 静默降级）
 * 3. 服务器章节缩略图（Chapters[].ImageTag）
 */
class SeekThumbnailSession internal constructor(
    private val server: MediaServer,
    private val item: LibraryItem,
    private val mediaSourceId: String?,
    private val http: OkHttpClient,
    private val bifCache: DiskLruFileCache?,
    private val bifFrameDecoder: (ByteArray, Int, Int, Long) -> BifFrameDecodeResult,
) {
    constructor(
        server: MediaServer,
        item: LibraryItem,
        mediaSourceId: String?,
        http: OkHttpClient,
        bifCache: DiskLruFileCache? = null,
    ) : this(server, item, mediaSourceId, http, bifCache, ::decodeBifFrameDefault)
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

    private class InFlightTile(
        val deferred: CompletableDeferred<Bitmap?>,
        val job: Job,
        var waiters: Int = 1,
        var pendingCancel: Job? = null,
    )

    private sealed interface BifFetchResult {
        data class Success(val bytes: ByteArray) : BifFetchResult
        data object DefinitiveNotFound : BifFetchResult
        data object TransientFailure : BifFetchResult
    }

    private val tileLock = Any()
    private val tileFetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlightTiles = HashMap<String, InFlightTile>()
    private val tileRetryAt = BoundedLruMap<Int, Long>(64)
    private val tileCache = object : LinkedHashMap<Int, Bitmap>(6, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Bitmap>?): Boolean =
            size > MAX_CACHED_TILES
    }

    private val bifMutex = Mutex()
    private var bifFailedAt: Long? = null
    private val bifKey = "bif_v2|${server.cacheScope()}|${item.id.length}:${item.id}|${mediaSourceId.orEmpty()}|w320"
    @Volatile private var bifIndex: BifIndex? = null
    @Volatile private var bifLoadedFromCache: Boolean = false

    private val chapterCache = BoundedLruMap<Int, ImageBitmap>(12)
    private val chapterRetryAt = BoundedLruMap<Int, Long>(64)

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
        val cached = synchronized(tileLock) {
            if (released) return null
            tileCache[coord.tileIndex]?.takeIf { !it.isRecycled }
        }
        val tileBitmap = cached ?: run {
            val encSrc = URLEncoder.encode(srcId, "UTF-8")
            val prefix = if (isEmby) "$base/emby" else base
            val url = "$prefix/Videos/${item.id}/Trickplay/${info.width}/${coord.tileIndex}.jpg?mediaSourceId=$encSrc"
            loadOrJoinTileBitmap(coord.tileIndex, url) ?: return null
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

    private suspend fun loadOrJoinTileBitmap(tileIndex: Int, tileUrl: String): Bitmap? {
        currentCoroutineContext().ensureActive()
        var jobToStart: Job? = null
        val entry: InFlightTile = synchronized(tileLock) {
            if (released) return null
            tileCache[tileIndex]?.takeIf { !it.isRecycled }?.let { return it }
            val existing = inFlightTiles[tileUrl]
            val retryAt = tileRetryAt[tileIndex]
            if (retryAt != null && retryAt - System.nanoTime() > 0L) return null
            if (existing != null && !existing.deferred.isCompleted) {
                existing.pendingCancel?.cancel()
                existing.pendingCancel = null
                existing.waiters += 1
                existing
            } else {
                val deferred = CompletableDeferred<Bitmap?>()
                lateinit var created: InFlightTile
                val job = tileFetchScope.launch(start = CoroutineStart.LAZY) {
                    try {
                        var missing = false
                        val fetched = fetchBitmap(tileUrl, MAX_TILE_PIXELS) { missing = true }
                        synchronized(tileLock) {
                            if (inFlightTiles[tileUrl] === created) {
                                if (!released && fetched != null) {
                                    tileCache[tileIndex] = fetched
                                    while (tileCache.values.sumOf { it.allocationByteCount.toLong() } > MAX_TILE_BYTES) {
                                        tileCache.remove(tileCache.keys.first())
                                    }
                                    tileRetryAt.remove(tileIndex)
                                } else if (!released) {
                                    val delayMs = if (missing) 15 * CachePolicy.MINUTE_MS else 3_000L
                                    tileRetryAt[tileIndex] = System.nanoTime() + delayMs * 1_000_000L
                                }
                                inFlightTiles.remove(tileUrl)
                            }
                        }
                        deferred.complete(fetched)
                    } catch (ce: CancellationException) {
                        synchronized(tileLock) {
                            if (inFlightTiles[tileUrl] === created) {
                                inFlightTiles.remove(tileUrl)
                            }
                        }
                        deferred.complete(null)
                        throw ce
                    } catch (t: Throwable) {
                        synchronized(tileLock) {
                            if (inFlightTiles[tileUrl] === created) {
                                inFlightTiles.remove(tileUrl)
                            }
                        }
                        deferred.complete(null)
                        if (t is Error) throw t
                    }
                }
                created = InFlightTile(deferred = deferred, job = job)
                inFlightTiles[tileUrl] = created
                jobToStart = job
                created
            }
        }
        return try {
            jobToStart?.start()
            entry.deferred.await()
        } finally {
            synchronized(tileLock) {
                entry.waiters -= 1
                if (entry.waiters == 0 && inFlightTiles[tileUrl] === entry) {
                    // 同一张瓦片内的下一次预览可接管下载。离开播放页仍立即取消整个会话。
                    entry.pendingCancel = tileFetchScope.launch {
                        delay(350L)
                        val cancel = synchronized(tileLock) {
                            if (entry.waiters == 0 && inFlightTiles[tileUrl] === entry) {
                                inFlightTiles.remove(tileUrl)
                                true
                            } else {
                                false
                            }
                        }
                        if (cancel) entry.job.cancel()
                    }
                }
            }
        }
    }

    private suspend fun loadBifFrame(positionMs: Long): ImageBitmap? {
        val loaded = bifIndex?.let { it to bifLoadedFromCache } ?: bifMutex.withLock {
            if (released) return null
            bifIndex?.let { it to bifLoadedFromCache } ?: loadBifIndex(skipCache = false)?.also { (parsed, fromCache) ->
                synchronized(tileLock) {
                    if (released) return null
                    bifIndex = parsed
                    bifLoadedFromCache = fromCache
                }
            }
        } ?: return null
        val (idx, fromCache) = loaded
        when (val decoded = decodeBifFrameAt(idx, positionMs)) {
            is BifFrameDecodeResult.Ok -> return decoded.bitmap
            BifFrameDecodeResult.Unavailable -> return null
            BifFrameDecodeResult.Corrupt -> {
                if (!fromCache) {
                    // 刚拉取的 BIF 存在坏帧：立即移除 7 天磁盘缓存，避免后续播放继续命中坏文件。
                    bifCache?.remove(bifKey)
                    return null
                }
                // 磁盘缓存中的 BIF 帧损坏：清理坏缓存并在当前会话立即重拉一次自愈。
                val refreshed = bifMutex.withLock {
                    if (released) return null
                    if (bifIndex === idx) {
                        bifCache?.remove(bifKey)
                        bifIndex = null
                        bifLoadedFromCache = false
                    }
                    bifIndex ?: loadBifIndex(skipCache = true)?.first?.also { parsed ->
                        synchronized(tileLock) {
                            if (released) return null
                            bifIndex = parsed
                            bifLoadedFromCache = false
                        }
                    }
                } ?: return null
                return when (val retryDecoded = decodeBifFrameAt(refreshed, positionMs)) {
                    is BifFrameDecodeResult.Ok -> retryDecoded.bitmap
                    BifFrameDecodeResult.Corrupt -> {
                        bifCache?.remove(bifKey)
                        null
                    }
                    BifFrameDecodeResult.Unavailable -> null
                }
            }
        }
    }

    private fun decodeBifFrameAt(idx: BifIndex, positionMs: Long): BifFrameDecodeResult = runCatching {
        idx.withFrame(positionMs) { bytes, offset, length ->
            bifFrameDecoder(bytes, offset, length, MAX_FRAME_PIXELS)
        } ?: BifFrameDecodeResult.Corrupt
    }.getOrDefault(BifFrameDecodeResult.Corrupt)

    private fun isSampleFrameCorrupt(idx: BifIndex): Boolean =
        decodeBifFrameAt(idx, 0L) == BifFrameDecodeResult.Corrupt

    private suspend fun loadBifIndex(skipCache: Boolean = false): Pair<BifIndex, Boolean>? {
        val now = bifClockMs()
        if (!skipCache) {
            bifFailedAt?.let { if (now - it in 0L until BIF_RETRY_MS) return null }
        }
        val cacheKey = bifKey
        val missingAt = bifNegativeCache[cacheKey]
        if (missingAt != null && now - missingAt in 0L until BIF_NEGATIVE_CACHE_TTL_MS) return null
        if (!skipCache) {
            bifCache?.get(cacheKey, MAX_BIF_BYTES)?.let { bytes ->
                val parsed = BifIndex.parse(bytes)
                if (parsed != null && !isSampleFrameCorrupt(parsed)) {
                    return parsed to true
                }
                bifCache.remove(cacheKey)
            }
        }
        val srcParam = mediaSourceId?.takeIf { it.isNotBlank() }?.let {
            "&MediaSourceId=${URLEncoder.encode(it, "UTF-8")}"
        }.orEmpty()
        val candidateUrls = if (isEmby) {
            listOf(
                "$base/emby/Videos/${item.id}/index.bif?Width=320$srcParam",
                "$base/Videos/${item.id}/index.bif?Width=320$srcParam",
            )
        } else {
            listOf(
                "$base/Videos/${item.id}/index.bif?Width=320$srcParam",
            )
        }
        var allMissing = true
        for (url in candidateUrls) {
            if (released) return null
            when (val res = fetchBifBytesCapped(url, MAX_BIF_BYTES)) {
                is BifFetchResult.Success -> {
                    val parsed = BifIndex.parse(res.bytes)
                    if (parsed != null && !isSampleFrameCorrupt(parsed)) {
                        bifCache?.put(cacheKey, res.bytes, CachePolicy.BIF_TTL_MS)
                        bifNegativeCache.remove(cacheKey)
                        return parsed to false
                    }
                    allMissing = false
                }
                BifFetchResult.DefinitiveNotFound -> Unit
                BifFetchResult.TransientFailure -> allMissing = false
            }
        }
        if (allMissing) bifNegativeCache[cacheKey] = bifClockMs() else bifFailedAt = bifClockMs()
        return null
    }

    private suspend fun loadChapterFrame(positionMs: Long): ImageBitmap? {
        val (chIdx, tag) = findChapterImageIndex(item.chapters, positionMs) ?: return null
        chapterCache[chIdx]?.let { return it }
        if (released) return null
        chapterRetryAt[chIdx]?.let { if (it - System.nanoTime() > 0L) return null }
        val prefix = if (isEmby) "$base/emby" else base
        val encTag = URLEncoder.encode(tag, "UTF-8")
        val url = "$prefix/Items/${item.id}/Images/Chapter/$chIdx?maxWidth=320&tag=$encTag"
        var missing = false
        val bmp = fetchBitmap(url, MAX_FRAME_PIXELS) { missing = true }?.asImageBitmap()
        synchronized(tileLock) {
            if (released) return null
            if (bmp != null) {
                chapterCache[chIdx] = bmp
                chapterRetryAt.remove(chIdx)
            } else {
                val delayMs = if (missing) 15 * CachePolicy.MINUTE_MS else 3_000L
                chapterRetryAt[chIdx] = System.nanoTime() + delayMs * 1_000_000L
            }
        }
        return bmp
    }

    private fun thumbnailRequest(url: String): Request {
        val target = if (isEmby) "$url&api_key=${URLEncoder.encode(token, "UTF-8")}" else url
        return Request.Builder().url(target).tag(PreviewRequest::class.java, PreviewRequest).apply {
            if (!isEmby) {
                header("X-Emby-Token", token)
                header("Authorization", "MediaBrowser Client=\"CineArk\", Token=\"$token\"")
            }
        }.build()
    }

    private suspend fun fetchBitmap(url: String, maxPixels: Long, onMissing: () -> Unit): Bitmap? = try {
        val req = thumbnailRequest(url)
        http.execute(req) { resp ->
            if (resp.code == 404 || resp.code == 405 || resp.code == 410) onMissing()
            if (!resp.isSuccessful) return@execute null
            val bytes = resp.body?.readPreviewBytes(MAX_IMAGE_BYTES) ?: return@execute null
            decodePreview(bytes, 0, bytes.size, maxPixels)
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Exception) {
        null
    }

    private suspend fun fetchBifBytesCapped(url: String, maxBytes: Int): BifFetchResult = try {
        val req = thumbnailRequest(url)
        http.execute(req) { resp ->
            val code = resp.code
            if (code == 404 || code == 405 || code == 410) {
                return@execute BifFetchResult.DefinitiveNotFound
            }
            if (!resp.isSuccessful) {
                return@execute BifFetchResult.TransientFailure
            }
            val bytes = resp.body?.readPreviewBytes(maxBytes) ?: return@execute BifFetchResult.TransientFailure
            BifFetchResult.Success(bytes)
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Exception) {
        BifFetchResult.TransientFailure
    }

    internal fun inFlightTileWaiterCount(): Int = synchronized(tileLock) {
        inFlightTiles.values.sumOf { it.waiters }
    }

    fun release() {
        released = true
        tileFetchScope.cancel()
        synchronized(tileLock) {
            tileCache.clear()
            inFlightTiles.values.forEach { it.deferred.complete(null) }
            inFlightTiles.clear()
        }
        bifIndex = null
        bifLoadedFromCache = false
        chapterCache.clear()
        chapterRetryAt.clear()
    }

    companion object {
        private const val MAX_CACHED_TILES = 4
        private const val MAX_TILE_BYTES = 32L * 1024 * 1024
        private const val MAX_TILE_PIXELS = MAX_TILE_BYTES / 4
        private const val MAX_FRAME_PIXELS = 512L * 512
        private const val MAX_IMAGE_BYTES = 6 * 1024 * 1024
        private const val BIF_RETRY_MS = 10_000L
        private const val MAX_BIF_BYTES = 16 * 1024 * 1024
        private const val BIF_NEGATIVE_CACHE_MAX_ENTRIES = 64
        internal const val BIF_NEGATIVE_CACHE_TTL_MS = 30L * CachePolicy.MINUTE_MS

        private val bifNegativeCache = BoundedLruMap<String, Long>(BIF_NEGATIVE_CACHE_MAX_ENTRIES)
        internal var bifClockMs: () -> Long = { System.currentTimeMillis() }

        internal fun clearBifNegativeCache() {
            bifNegativeCache.clear()
        }
    }
}
