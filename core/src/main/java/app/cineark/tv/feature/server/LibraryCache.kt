package app.cineark.tv.feature.server

import android.content.Context
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.LibraryCacheStorage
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
    val nextUpItems: List<LibraryItem> = emptyList(),
)

object LibraryCache {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun removeAccount(ctx: Context, id: String, remaining: Set<String>) =
        LibraryCacheStorage.removeAccount(ctx, id, remaining)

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
        nextUpItems = nextUpItems.map { it.normalized() },
        libraryViews = libraryViews.map { it.copy(imageUrl = normalizeUrl(it.imageUrl)) },
        librarySections = librarySections.map { sec ->
            sec.copy(
                view = sec.view.copy(imageUrl = normalizeUrl(sec.view.imageUrl)),
                items = sec.items.map { it.normalized() },
            )
        },
    )

    // 首页、视图统一在反序列化后验证归属与硬过期时间。没有账号标识的旧快照也必须重新拉取。
    private fun readSnapshot(
        f: File,
        accountScope: String,
        maxAgeMs: Long = CachePolicy.HOME_CACHE_HARD_TTL_MS,
        nowMs: Long = System.currentTimeMillis(),
    ): CachedHome? {
        if (accountScope.isBlank() || !f.isFile) return null
        val decoded = json.decodeFromString(CachedHome.serializer(), f.readText())
            .takeIf { it.accountScope == accountScope } ?: return null
        if (maxAgeMs > 0L) {
            val snapshotTs = if (decoded.cachedAtMs > 1L) decoded.cachedAtMs else f.lastModified()
            if (snapshotTs > 0L && nowMs - snapshotTs > maxAgeMs) return null
        }
        return decoded
    }

    suspend fun read(
        ctx: Context,
        serverId: String,
        accountScope: String,
        maxAgeMs: Long = CachePolicy.HOME_CACHE_HARD_TTL_MS,
        nowMs: Long = System.currentTimeMillis(),
        hydrateBaseUrl: String? = null,
        hydrateToken: String? = null,
        isEmby: Boolean = false,
    ): CachedHome? = withContext(Dispatchers.IO) {
        runCatching {
            readSnapshot(LibraryCacheStorage.homeFile(ctx, serverId), accountScope, maxAgeMs = maxAgeMs, nowMs = nowMs)
                ?.normalized()
                ?.hydratedForServer(hydrateBaseUrl, hydrateToken, isEmby)
        }.getOrNull()
    }

    suspend fun write(ctx: Context, serverId: String, home: CachedHome) = withContext(Dispatchers.IO) {
        require(!home.accountScope.isNullOrBlank())
        runCatching {
            val f = LibraryCacheStorage.homeFile(ctx, serverId)
            val stamped = (if (home.cachedAtMs > 0L) home else home.copy(cachedAtMs = System.currentTimeMillis()))
                .sanitizedForDisk()
            LibraryCacheStorage.writeAccountFile(serverId, f, json.encodeToString(CachedHome.serializer(), stamped))
        }
        Unit
    }

    suspend fun profileSyncedAt(ctx: Context, id: String, scope: String): Long? =
        LibraryCacheStorage.profileSyncedAt(ctx, id, scope)

    suspend fun profileLastWatchedAt(ctx: Context, id: String, scope: String): Long? =
        LibraryCacheStorage.profileLastWatchedAt(ctx, id, scope)

    suspend fun recordProfileSync(ctx: Context, id: String, scope: String, time: Long, lastWatchedMs: Long? = null) =
        LibraryCacheStorage.recordProfileSync(ctx, id, scope, time, lastWatchedMs)

    suspend fun readView(
        ctx: Context,
        serverId: String,
        viewId: String,
        accountScope: String,
        maxAgeMs: Long = CachePolicy.LIBRARY_CACHE_MAX_AGE_MS,
        nowMs: Long = System.currentTimeMillis(),
        hydrateBaseUrl: String? = null,
        hydrateToken: String? = null,
        isEmby: Boolean = false,
    ): List<LibraryItem>? = withContext(Dispatchers.IO) {
        runCatching {
            readSnapshot(LibraryCacheStorage.viewFile(ctx, serverId, viewId), accountScope, maxAgeMs = maxAgeMs, nowMs = nowMs)
                ?.normalized()
                ?.hydratedForServer(hydrateBaseUrl, hydrateToken, isEmby)
                ?.items
        }.getOrNull()
    }

    suspend fun writeView(
        ctx: Context, serverId: String, viewId: String, accountScope: String, items: List<LibraryItem>,
    ) = withContext(Dispatchers.IO) {
        require(accountScope.isNotBlank())
        runCatching {
            val f = LibraryCacheStorage.viewFile(ctx, serverId, viewId)
            val payload = CachedHome(items = items, cachedAtMs = System.currentTimeMillis(), accountScope = accountScope)
                .sanitizedForDisk()
            LibraryCacheStorage.writeAccountFile(serverId, f, json.encodeToString(CachedHome.serializer(), payload))
        }
        Unit
    }

    suspend fun prune(
        ctx: Context,
        validServerIds: Set<String>,
        maxAgeMs: Long = CachePolicy.LIBRARY_CACHE_MAX_AGE_MS,
        nowMs: Long = System.currentTimeMillis(),
    ) = LibraryCacheStorage.prune(ctx, validServerIds, maxAgeMs = maxAgeMs, nowMs = nowMs)

    suspend fun clearServer(ctx: Context, serverId: String) =
        LibraryCacheStorage.clearServer(ctx, serverId)

    suspend fun clearAll(ctx: Context) =
        LibraryCacheStorage.clearAll(ctx)

    fun totalBytes(ctx: Context): Long =
        LibraryCacheStorage.totalBytes(ctx)
}
