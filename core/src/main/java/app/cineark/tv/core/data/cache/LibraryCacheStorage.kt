package app.cineark.tv.core.data.cache

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 首页与视图磁盘缓存的纯文件系统存储层（无 feature 模型依赖）。
 * 统一持有账号删除墓碑集合 [removed] 与互斥锁，避免删除与并发回写竞态。
 */
object LibraryCacheStorage {
    const val CHARTS_FILE_NAME = "home_charts.json"

    private val removed = mutableSetOf<String>()

    fun safeKey(raw: String): String = raw.replace(Regex("[^A-Za-z0-9._-]"), "_")

    fun homeFile(ctx: Context, serverId: String): File =
        File(File(ctx.filesDir, "home_cache"), "${safeKey(serverId)}.json")

    fun profileFile(ctx: Context, serverId: String): File =
        File(ctx.filesDir, "home_cache/${safeKey(serverId)}.profile")

    fun viewFile(ctx: Context, serverId: String, viewId: String): File {
        val safe = safeKey("${serverId}_${viewId}")
        return File(File(ctx.filesDir, "view_cache"), "$safe.json")
    }

    @Synchronized
    fun writeAccountFile(id: String, file: File, data: String) {
        if (id !in removed) writeTextAtomic(file, data)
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

    suspend fun removeAccount(ctx: Context, id: String, remaining: Set<String>) = withContext(Dispatchers.IO) {
        synchronized(this@LibraryCacheStorage) {
            removed.add(id)
            val safe = safeKey(id)
            val live = remaining.map(::safeKey)
            if (safe !in live) {
                for (f in listOf(homeFile(ctx, id), profileFile(ctx, id))) {
                    if (f.name != CHARTS_FILE_NAME && f.exists()) check(f.delete())
                }
            }
            File(ctx.filesDir, "view_cache").listFiles()?.forEach { f ->
                if (f.isFile && f.name.startsWith("${safe}_") && live.none { f.name.startsWith("${it}_") }) {
                    check(f.delete())
                }
            }
        }
    }

    suspend fun profileSyncedAt(ctx: Context, id: String, scope: String): Long? = withContext(Dispatchers.IO) {
        runCatching {
            val lines = profileFile(ctx, id).readLines()
            lines.getOrNull(1)?.toLongOrNull()?.takeIf { lines.firstOrNull() == scope }
        }.getOrNull()
    }

    /** 读取落盘的远端最近观看毫秒时间戳：`> 0` 为真实时间，`-1` 表示已探测且远端无观看记录，`null` 表示旧版缓存尚未探测。 */
    suspend fun profileLastWatchedAt(ctx: Context, id: String, scope: String): Long? = withContext(Dispatchers.IO) {
        runCatching {
            val lines = profileFile(ctx, id).readLines()
            lines.getOrNull(2)?.toLongOrNull()?.takeIf { lines.firstOrNull() == scope }
        }.getOrNull()
    }

    suspend fun recordProfileSync(
        ctx: Context,
        id: String,
        scope: String,
        time: Long,
        lastWatchedMs: Long? = null,
    ) = withContext(Dispatchers.IO) {
        val payload = if (lastWatchedMs != null) "$scope\n$time\n$lastWatchedMs" else "$scope\n$time"
        runCatching { writeAccountFile(id, profileFile(ctx, id), payload) }
        Unit
    }

    /** 清理已删除账号遗留的孤儿缓存及超期首页/视图快照（保留 home_charts.json）。 */
    suspend fun prune(
        ctx: Context,
        validServerIds: Set<String>,
        maxAgeMs: Long = CachePolicy.LIBRARY_CACHE_MAX_AGE_MS,
        nowMs: Long = System.currentTimeMillis(),
    ) = withContext(Dispatchers.IO) {
        val validSafeIds = validServerIds.map(::safeKey).toSet()
        val cutoff = nowMs - maxAgeMs
        val homeDir = File(ctx.filesDir, "home_cache")
        if (homeDir.isDirectory) {
            homeDir.listFiles()?.forEach { f ->
                if (!f.isFile || f.extension.lowercase() !in setOf("json", "profile")) return@forEach
                if (f.name == CHARTS_FILE_NAME) return@forEach
                val base = f.nameWithoutExtension
                val isOrphan = base !in validSafeIds && f.lastModified() < nowMs
                val isExpiredSnapshot = f.extension.equals("json", ignoreCase = true) && f.lastModified() < cutoff
                if (isOrphan || isExpiredSnapshot) {
                    runCatching { f.delete() }
                }
            }
        }
        val viewDir = File(ctx.filesDir, "view_cache")
        if (viewDir.isDirectory) {
            viewDir.listFiles()?.forEach { f ->
                if (!f.isFile || !f.name.endsWith(".json", ignoreCase = true)) return@forEach
                val belongsToValid = validSafeIds.any { f.name.startsWith("${it}_") }
                if ((!belongsToValid && f.lastModified() < nowMs) || f.lastModified() < cutoff) {
                    runCatching { f.delete() }
                }
            }
        }
    }

    /** 清除指定账号的首页磁盘快照（如 HTTP 401 凭据失效时停用私有缓存，不标记账号已删除）。 */
    suspend fun clearServer(ctx: Context, serverId: String) = withContext(Dispatchers.IO) {
        synchronized(this@LibraryCacheStorage) {
            val f = homeFile(ctx, serverId)
            if (f.isFile && f.name != CHARTS_FILE_NAME) {
                runCatching { f.delete() }
            }
        }
    }

    /** 清除所有首页与视图快照（不删除 home_charts.json，由 HomeChartsRepository 独立管理）。 */
    suspend fun clearAll(ctx: Context) = withContext(Dispatchers.IO) {
        synchronized(this@LibraryCacheStorage) {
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
