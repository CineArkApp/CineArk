package app.cineark.tv.core.data.cache

import android.content.Context
import app.cineark.tv.core.data.cache.db.MetadataCacheDao
import app.cineark.tv.core.data.home.HomeChartsRepository
import app.cineark.tv.feature.update.UpdateCoordinator
import coil3.SingletonImageLoader
import coil3.annotation.ExperimentalCoilApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** 本地缓存占用分类统计。 */
data class CacheSizeBreakdown(
    val dataBytes: Long,
    val imageBytes: Long,
    val thumbnailBytes: Long,
) {
    val totalBytes: Long get() = dataBytes + imageBytes + thumbnailBytes

    fun formatSummary(): String {
        if (totalBytes < 1024L) return "暂无本地缓存"
        val nonImage = dataBytes + thumbnailBytes
        return "占用 ${CacheStorageManager.formatBytes(totalBytes)}（图片 ${CacheStorageManager.formatBytes(imageBytes)} · 数据 ${CacheStorageManager.formatBytes(nonImage)}）"
    }
}

/** 统一管理元数据 Room 缓存、首页榜单/视图快照、弹幕磁盘缓存、BIF 缩略图与 Coil 图片缓存。 */
object CacheStorageManager {

    private const val COIL_CACHE_DIR = "coil3_disk_cache"
    private const val CONTENT_DB_NAME = "content_cache.db"

    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "${safe} B"
            safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
            safe < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
            else -> String.format(Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
        }
    }

    suspend fun measure(
        ctx: Context,
        danmakuCache: DiskLruFileCache,
        bifCache: DiskLruFileCache,
    ): CacheSizeBreakdown = withContext(Dispatchers.IO) {
        val dbBytes = listOf(
            ctx.getDatabasePath(CONTENT_DB_NAME),
            ctx.getDatabasePath("$CONTENT_DB_NAME-wal"),
            ctx.getDatabasePath("$CONTENT_DB_NAME-shm"),
        ).sumOf { if (it.isFile) it.length() else 0L }
        val chartsFile = File(File(ctx.filesDir, "home_cache"), "home_charts.json")
        val chartsBytes = if (chartsFile.isFile) chartsFile.length() else 0L
        val libraryBytes = LibraryCache.totalBytes(ctx)
        val danmakuBytes = danmakuCache.totalBytes()
        val updateBytes = dirSizeBytes(File(ctx.cacheDir, "update"))
        val imageBytes = dirSizeBytes(File(ctx.cacheDir, COIL_CACHE_DIR))
        val thumbBytes = bifCache.totalBytes()
        CacheSizeBreakdown(
            dataBytes = dbBytes + chartsBytes + libraryBytes + danmakuBytes + updateBytes,
            imageBytes = imageBytes,
            thumbnailBytes = thumbBytes,
        )
    }

    suspend fun pruneAll(
        ctx: Context,
        metadataDao: MetadataCacheDao,
        danmakuCache: DiskLruFileCache,
        bifCache: DiskLruFileCache,
        validServerIds: Set<String>,
        nowMs: Long = System.currentTimeMillis(),
    ) = withContext(Dispatchers.IO) {
        runCatching { metadataDao.pruneExpired(nowMs) }
        runCatching { danmakuCache.prune() }
        runCatching { bifCache.prune() }
        runCatching { LibraryCache.prune(ctx, validServerIds, nowMs = nowMs) }
        runCatching { UpdateCoordinator.pruneStaleApks(ctx, nowMs = nowMs) }
        Unit
    }

    @OptIn(ExperimentalCoilApi::class)
    suspend fun clearAll(
        ctx: Context,
        metadataDao: MetadataCacheDao,
        homeChartsRepo: HomeChartsRepository,
        danmakuCache: DiskLruFileCache,
        bifCache: DiskLruFileCache,
    ) = withContext(Dispatchers.IO) {
        runCatching { metadataDao.clearAllTables() }
        runCatching { homeChartsRepo.clearCache() }
        runCatching { LibraryCache.clearAll(ctx) }
        runCatching { danmakuCache.clear() }
        runCatching { bifCache.clear() }
        runCatching { UpdateCoordinator.onUpdated(ctx) }
        runCatching {
            val loader = SingletonImageLoader.get(ctx)
            loader.memoryCache?.clear()
            loader.diskCache?.clear()
        }
        Unit
    }

    private fun dirSizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        var total = 0L
        dir.walkTopDown().forEach { f ->
            if (f.isFile) total += f.length()
        }
        return total
    }
}
