package app.cineark.tv.feature.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.clientPlatform
import app.cineark.tv.core.data.cache.BoundedLruMap
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.DiskLruFileCache
import app.cineark.tv.core.data.net.PreviewRequest
import app.cineark.tv.core.data.net.allowServerCleartextIf
import app.cineark.tv.core.data.net.execute
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaBrowserApiClient.Companion.applyMediaBrowserHeaders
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
import app.cineark.tv.feature.server.cacheScope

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

    private data class LoadedBif(
        val index: BifIndex,
        val fromCache: Boolean,
    )

    private val bifMutex = Mutex()
    private var bifFailedAt: Long? = null
    private val bifKey = "bif_v2|${server.cacheScope()}|${item.id.length}:${item.id}|${mediaSourceId.orEmpty()}|w320"
    @Volatile private var loadedBif: LoadedBif? = null

    private val chapterCache = BoundedLruMap<Int, Bitmap>(12)
    private val chapterRetryAt = BoundedLruMap<Int, Long>(64)
    private val taglessChapterProbeMutex = Mutex()
    @Volatile private var taglessChapterSupported: Boolean? = null

    @Volatile private var released = false

    private suspend fun loadScrubFrame(positionMs: Long): Bitmap? {
        // 1. Jellyfin Trickplay 雪碧图
        if (trickplayEntry != null) {
            loadTrickplayFrame(trickplayEntry.first, trickplayEntry.second, positionMs)?.let { return it }
        }

        // 2. Emby BIF（或 Jellyfin 兼容插件）
        return loadBifFrame(positionMs)
    }

    suspend fun thumbnailAt(positionMs: Long): Bitmap? = withContext(Dispatchers.IO) {
        if (released || token.isBlank()) return@withContext null
        loadScrubFrame(positionMs) ?: loadChapterFrame(positionMs)
    }

    /** 章节卡片缩略图：优先读取服务端对应章节封面图（单张直取），未命中时仅回退 Trickplay / BIF，避免误用前序带 tag 章节图并允许单次探测无 tag 章节图。 */
    suspend fun chapterThumbnailAt(
        serverChapterIndex: Int,
        imageTag: String?,
        startMs: Long,
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (released || token.isBlank()) return@withContext null
        val tag = imageTag?.takeIf { it.isNotBlank() }
        if (tag != null && serverChapterIndex >= 0) {
            loadChapterFrameByIndex(serverChapterIndex, tag)?.let { return@withContext it }
        }
        loadScrubFrame(startMs)?.let { return@withContext it }
        if (tag == null && serverChapterIndex >= 0 && taglessChapterSupported != false) {
            val supported = taglessChapterSupported
            if (supported == true) {
                return@withContext loadChapterFrameByIndex(serverChapterIndex, null)
            }
            return@withContext taglessChapterProbeMutex.withLock {
                if (released || taglessChapterSupported == false) return@withLock null
                if (taglessChapterSupported == true) {
                    return@withLock loadChapterFrameByIndex(serverChapterIndex, null)
                }
                var missing = false
                val probed = loadChapterFrameByIndex(serverChapterIndex, null) { missing = true }
                if (probed != null) {
                    taglessChapterSupported = true
                } else if (missing) {
                    taglessChapterSupported = false
                }
                probed
            }
        }
        null
    }

    private suspend fun loadTrickplayFrame(
        srcId: String,
        info: TrickplayInfo,
        positionMs: Long,
    ): Bitmap? {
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
            Bitmap.createBitmap(tileBitmap, x, y, w, h)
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

    private suspend fun loadBifFrame(positionMs: Long): Bitmap? {
        val loaded = loadedBif ?: bifMutex.withLock {
            if (released) return null
            loadedBif ?: loadBifIndex(skipCache = false)?.also { entry ->
                synchronized(tileLock) {
                    if (released) return null
                    loadedBif = entry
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
                    if (loadedBif?.index === idx) {
                        bifCache?.remove(bifKey)
                        loadedBif = null
                    }
                    loadedBif?.index ?: loadBifIndex(skipCache = true)?.also { entry ->
                        synchronized(tileLock) {
                            if (released) return null
                            loadedBif = entry
                        }
                    }?.index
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

    private suspend fun loadBifIndex(skipCache: Boolean = false): LoadedBif? {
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
                    return LoadedBif(parsed, fromCache = true)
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
                        return LoadedBif(parsed, fromCache = false)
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

    private suspend fun loadChapterFrame(positionMs: Long): Bitmap? {
        val (chIdx, tag) = findChapterImageIndex(item.chapters, positionMs) ?: return null
        return loadChapterFrameByIndex(chIdx, tag)
    }

    private suspend fun loadChapterFrameByIndex(
        chIdx: Int,
        tag: String?,
        onMissingOut: (() -> Unit)? = null,
    ): Bitmap? {
        chapterCache[chIdx]?.let { return it }
        if (released) return null
        chapterRetryAt[chIdx]?.let { if (it - System.nanoTime() > 0L) return null }
        val query = if (!tag.isNullOrBlank()) {
            "?maxWidth=320&tag=${URLEncoder.encode(tag, "UTF-8")}"
        } else {
            "?maxWidth=320"
        }
        val candidateUrls = if (isEmby) {
            listOf(
                "$base/emby/Items/${item.id}/Images/Chapter/$chIdx$query",
                "$base/Items/${item.id}/Images/Chapter/$chIdx$query",
            )
        } else {
            listOf("$base/Items/${item.id}/Images/Chapter/$chIdx$query")
        }
        var bmp: Bitmap? = null
        var allMissing = true
        for (url in candidateUrls) {
            if (released) return null
            var curMissing = false
            val fetched = fetchBitmap(url, MAX_FRAME_PIXELS) { curMissing = true }
            if (fetched != null) {
                bmp = fetched
                allMissing = false
                break
            }
            if (!curMissing) allMissing = false
        }
        synchronized(tileLock) {
            if (released) return null
            if (bmp != null) {
                chapterCache[chIdx] = bmp
                chapterRetryAt.remove(chIdx)
            } else {
                if (allMissing) onMissingOut?.invoke()
                val delayMs = if (allMissing) 15 * CachePolicy.MINUTE_MS else 3_000L
                chapterRetryAt[chIdx] = System.nanoTime() + delayMs * 1_000_000L
            }
        }
        return bmp
    }

    private fun thumbnailRequest(url: String): Request {
        val target = if (isEmby) {
            val sep = if ('?' in url) '&' else '?'
            "$url${sep}api_key=${URLEncoder.encode(token, "UTF-8")}"
        } else url
        return Request.Builder()
            .url(target)
            .tag(PreviewRequest::class.java, PreviewRequest)
            .allowServerCleartextIf(target.startsWith("http://", ignoreCase = true))
            .applyMediaBrowserHeaders(
                deviceId = clientPlatform.embyDeviceId,
                token = token,
                includeStandardAuthorization = !isEmby,
            )
            .header("Accept", "*/*")
            .build()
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
        loadedBif = null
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

        fun clearBifNegativeCache() {
            bifNegativeCache.clear()
        }
    }
}
