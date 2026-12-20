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
)

object LibraryCache {
    private val json = Json { ignoreUnknownKeys = true }

    private fun file(ctx: Context, serverId: String): File {
        val safe = serverId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(File(ctx.filesDir, "home_cache"), "$safe.json")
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

    suspend fun read(ctx: Context, serverId: String): CachedHome? = withContext(Dispatchers.IO) {
        runCatching {
            val f = file(ctx, serverId)
            if (!f.exists()) return@runCatching null
            json.decodeFromString(CachedHome.serializer(), f.readText()).normalized()
        }.getOrNull()
    }

    suspend fun write(ctx: Context, serverId: String, home: CachedHome) = withContext(Dispatchers.IO) {
        runCatching {
            val f = file(ctx, serverId)
            f.parentFile?.mkdirs()
            f.writeText(json.encodeToString(CachedHome.serializer(), home))
        }
        Unit
    }

    private fun viewFile(ctx: Context, serverId: String, viewId: String): File {
        val safe = "${serverId}_${viewId}".replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(File(ctx.filesDir, "view_cache"), "$safe.json")
    }

    suspend fun readView(ctx: Context, serverId: String, viewId: String): List<LibraryItem>? = withContext(Dispatchers.IO) {
        runCatching {
            val f = viewFile(ctx, serverId, viewId)
            if (!f.exists()) return@runCatching null
            json.decodeFromString(CachedHome.serializer(), f.readText()).normalized().items
        }.getOrNull()
    }

    suspend fun writeView(ctx: Context, serverId: String, viewId: String, items: List<LibraryItem>) = withContext(Dispatchers.IO) {
        runCatching {
            val f = viewFile(ctx, serverId, viewId)
            f.parentFile?.mkdirs()
            f.writeText(json.encodeToString(CachedHome.serializer(), CachedHome(items = items)))
        }
        Unit
    }
}
