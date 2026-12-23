package app.cineark.tv.core.data.cache

import android.content.Context
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 首页数据磁盘缓存：上次 browse/resume/views/sections 的结果落盘。
 * 冷启动时先读缓存秒开首页，再在后台用网络结果刷新（服务器慢时避免长时间"正在载入媒体库…"）。
 */
@Serializable
data class CachedHome(
    val items: List<LibraryItem> = emptyList(),
    val resumeItems: List<LibraryItem> = emptyList(),
    val libraryViews: List<MediaLibraryView> = emptyList(),
    val librarySections: List<HomeLibrarySection> = emptyList(),
    val cachedAtMs: Long = 0L,
    val accountScope: String? = null,
)

object LibraryCache {
    private val json = Json { ignoreUnknownKeys = true }
    private const val CHARTS_FILE_NAME = "home_charts.json"

    private fun safeKey(raw: String): String = raw.replace(Regex("[^A-Za-z0-9._-]"), "_")

    private fun file(ctx: Context, serverId: String): File {
        return File(File(ctx.filesDir, "home_cache"), "${safeKey(serverId)}.json")
    }

    private fun normalizeUrl(url: String?): String? = url?.replace(Regex("^(?i)(https?)://")) {
        it.groupValues[1].lowercase() + "://"
    }

    private fun LibraryItem.normalized(): LibraryItem = copy(
        imageTag = normalizeUrl(imageTag),
        backdropUrl = normalizeUrl(backdropUrl),
        logoUrl = normalizeUrl(logoUrl),
    )

    private fun CachedHome.normalized(): CachedHome = copy(
        items = items.map { it.normalized() },
        resumeItems = resumeItems.map { it.normalized() },
        libraryViews = libraryViews.map { it.copy(imageUrl = normalizeUrl(it.imageUrl)) },
        librarySections = librarySections.map { sec ->
            sec.copy(
                view = sec.view.copy(imageUrl = normalizeUrl(sec.view.imageUrl)),
                items = sec.items.map { it.normalized() },
            )
        },
    )

    // 首页、视图统一在反序列化后验证归属。没有账号标识的旧快照也必须重新拉取。
    private fun readSnapshot(f: File, accountScope: String): CachedHome? {
        if (accountScope.isBlank() || !f.isFile) return null
        return json.decodeFromString(CachedHome.serializer(), f.readText())
            .takeIf { it.accountScope == accountScope }
    }

    suspend fun read(ctx: Context, serverId: String, accountScope: String): CachedHome? = withContext(Dispatchers.IO) {
        runCatching {
            readSnapshot(file(ctx, serverId), accountScope)?.normalized()
        }.getOrNull()
    }

    private fun writeTextAtomic(target: File, content: String) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp.${System.nanoTime()}")
        try {
            tmp.writeText(content)
            if (!tmp.renameTo(target)) {
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    target.writeText(content)
                    tmp.delete()
                }
            }
        } catch (t: Throwable) {
            runCatching { tmp.delete() }
            throw t
        }
    }

    suspend fun write(ctx: Context, serverId: String, home: CachedHome) = withContext(Dispatchers.IO) {
        require(!home.accountScope.isNullOrBlank())
        runCatching {
            val f = file(ctx, serverId)
            val stamped = if (home.cachedAtMs > 0L) home else home.copy(cachedAtMs = System.currentTimeMillis())
            writeTextAtomic(f, json.encodeToString(CachedHome.serializer(), stamped))
        }
        Unit
    }

    private fun profileFile(ctx: Context, serverId: String) =
        File(ctx.filesDir, "home_cache/${safeKey(serverId)}.profile")

    suspend fun profileSyncedAt(ctx: Context, id: String, scope: String): Long? = withContext(Dispatchers.IO) {
        runCatching {
            val lines = profileFile(ctx, id).readLines()
            lines.getOrNull(1)?.toLongOrNull()?.takeIf { lines.firstOrNull() == scope }
        }.getOrNull()
    }

    suspend fun recordProfileSync(ctx: Context, id: String, scope: String, time: Long) = withContext(Dispatchers.IO) {
        runCatching { writeTextAtomic(profileFile(ctx, id), "$scope\n$time") }
        Unit
    }

    private fun viewFile(ctx: Context, serverId: String, viewId: String): File {
        val safe = safeKey("${serverId}_${viewId}")
        return File(File(ctx.filesDir, "view_cache"), "$safe.json")
    }

    suspend fun readView(
        ctx: Context, serverId: String, viewId: String, accountScope: String,
    ): List<LibraryItem>? = withContext(Dispatchers.IO) {
        runCatching {
            readSnapshot(viewFile(ctx, serverId, viewId), accountScope)?.normalized()?.items
        }.getOrNull()
    }

    suspend fun writeView(
        ctx: Context, serverId: String, viewId: String, accountScope: String, items: List<LibraryItem>,
    ) = withContext(Dispatchers.IO) {
        require(accountScope.isNotBlank())
        runCatching {
            val f = viewFile(ctx, serverId, viewId)
            val payload = CachedHome(items = items, cachedAtMs = System.currentTimeMillis(), accountScope = accountScope)
            writeTextAtomic(f, json.encodeToString(CachedHome.serializer(), payload))
        }
        Unit
    }

    /** 清理已删除账号遗留的孤儿缓存及超期视图快照（保留 home_charts.json）。 */
    suspend fun prune(
        ctx: Context,
        validServerIds: Set<String>,
        maxAgeMs: Long = CachePolicy.LIBRARY_CACHE_MAX_AGE_MS,
        nowMs: Long = System.currentTimeMillis(),
    ) = withContext(Dispatchers.IO) {
        val validSafeIds = validServerIds.map(::safeKey).toSet()
        val homeDir = File(ctx.filesDir, "home_cache")
        if (homeDir.isDirectory) {
            homeDir.listFiles()?.forEach { f ->
                if (!f.isFile || f.extension.lowercase() !in setOf("json", "profile")) return@forEach
                if (f.name == CHARTS_FILE_NAME) return@forEach
                val base = f.nameWithoutExtension
                if (base !in validSafeIds && f.lastModified() < nowMs) {
                    runCatching { f.delete() }
                }
            }
        }
        val viewDir = File(ctx.filesDir, "view_cache")
        if (viewDir.isDirectory) {
            val cutoff = nowMs - maxAgeMs
            viewDir.listFiles()?.forEach { f ->
                if (!f.isFile || !f.name.endsWith(".json", ignoreCase = true)) return@forEach
                val belongsToValid = validSafeIds.any { f.name.startsWith("${it}_") }
                if ((!belongsToValid && f.lastModified() < nowMs) || f.lastModified() < cutoff) {
                    runCatching { f.delete() }
                }
            }
        }
    }

    /** 清除所有首页与视图快照（不删除 home_charts.json，由 HomeChartsRepository 独立管理）。 */
    suspend fun clearAll(ctx: Context) = withContext(Dispatchers.IO) {
        val homeDir = File(ctx.filesDir, "home_cache")
        if (homeDir.isDirectory) {
            homeDir.listFiles()?.forEach { f ->
                if (f.isFile && f.name != CHARTS_FILE_NAME) runCatching { f.delete() }
            }
        }
        val viewDir = File(ctx.filesDir, "view_cache")
        if (viewDir.isDirectory) {
            viewDir.listFiles()?.forEach { f ->
                if (f.isFile) runCatching { f.delete() }
            }
        }
    }

    /** 统计首页与视图快照磁盘占用字节数（不含 home_charts.json）。 */
    fun totalBytes(ctx: Context): Long {
        var total = 0L
        val homeDir = File(ctx.filesDir, "home_cache")
        if (homeDir.isDirectory) {
            homeDir.listFiles()?.forEach { f ->
                if (f.isFile && f.name != CHARTS_FILE_NAME) total += f.length()
            }
        }
        val viewDir = File(ctx.filesDir, "view_cache")
        if (viewDir.isDirectory) {
            viewDir.listFiles()?.forEach { f ->
                if (f.isFile) total += f.length()
            }
        }
        return total
    }
}
