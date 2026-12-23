package app.cineark.tv.core.auth

import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.model.AccountAvatarPresets
import app.cineark.tv.core.auth.model.AccountIconCatalog
import app.cineark.tv.core.auth.model.AccountLibraryIcon
import app.cineark.tv.core.data.cache.CachePolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

/**
 * 在线图标目录加载与本地头像缓存仓库。
 *
 * - 优先从内存/磁盘缓存秒出，再按需请求已配置的在线 JSON 目录并去重；未配置目录时不发起外部请求。
 * - 保存「图标库」头像时将图片落盘到 `filesDir/account-avatars/<safeName>`，离线也可展示。
 */
class AccountIconCatalogRepository(
    private val http: OkHttpClient,
    private val filesDir: File? = null,
    private val catalogUrls: List<String> = AccountAvatarPresets.CATALOG_MIRROR_URLS,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val catalogTtlMs: Long = CachePolicy.ICON_CATALOG_SOFT_TTL_MS,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    @Volatile
    private var memoryCache: List<AccountLibraryIcon>? = null
    @Volatile
    private var memoryCachedAtMs: Long = 0L

    suspend fun loadCatalog(forceRefresh: Boolean = false): List<AccountLibraryIcon> {
        val now = clockMs()
        if (!forceRefresh) {
            val mem = memoryCache
            if (!mem.isNullOrEmpty() && now - memoryCachedAtMs < catalogTtlMs) return mem
            readCachedFile(requireFresh = true, nowMs = now)?.let { cached ->
                if (cached.isNotEmpty()) {
                    memoryCache = cached
                    memoryCachedAtMs = cacheFile()?.lastModified() ?: now
                    return cached
                }
            }
        }
        return mutex.withLock {
            val lockNow = clockMs()
            if (!forceRefresh) {
                val mem = memoryCache
                if (!mem.isNullOrEmpty() && lockNow - memoryCachedAtMs < catalogTtlMs) return@withLock mem
            }
            val (loaded, fromNetwork) = withContext(Dispatchers.IO) { fetchFromMirrors() }
            if (fromNetwork) {
                val stamp = clockMs()
                memoryCache = loaded
                memoryCachedAtMs = stamp
                if (loaded.isNotEmpty()) {
                    writeCachedFile(loaded, stamp)
                }
            } else if (memoryCache.isNullOrEmpty() && loaded.isNotEmpty()) {
                memoryCache = loaded
                memoryCachedAtMs = cacheFile()?.lastModified() ?: 0L
            }
            loaded
        }
    }

    /** 将在线图标保存到 `filesDir/account-avatars/` 并返回补齐 `fileName` 的 [AccountAvatar.Library]；失败则保留原 `imageUrl`。 */
    suspend fun cacheLibraryAvatar(avatar: AccountAvatar.Library): AccountAvatar.Library {
        val dir = filesDir ?: return avatar
        val url = avatar.imageUrl.trim()
        if (url.isBlank()) return avatar
        return withContext(Dispatchers.IO) {
            runCatching {
                val avatarDir = File(dir, "account-avatars").apply { mkdirs() }
                val hash = sha256Short(url)
                val ext = url.substringBefore('?').substringAfterLast('.', "").lowercase()
                    .takeIf { it in setOf("png", "jpg", "jpeg", "webp", "svg") } ?: "png"
                val fileName = "icon_$hash.$ext"
                val outFile = File(avatarDir, fileName)
                if (!outFile.isFile || outFile.length() == 0L) {
                    val req = Request.Builder().url(url).build()
                    http.newCall(req).execute().use { resp ->
                        check(resp.isSuccessful) { "HTTP ${resp.code}" }
                        val bytes = resp.body?.bytes() ?: error("empty icon body")
                        check(bytes.isNotEmpty() && bytes.size <= 4 * 1024 * 1024) { "invalid icon size" }
                        writeBytesAtomic(outFile, bytes)
                    }
                }
                avatar.copy(fileName = fileName)
            }.getOrDefault(avatar)
        }
    }

    private fun fetchFromMirrors(): Pair<List<AccountLibraryIcon>, Boolean> {
        val urls = catalogUrls.map { it.trim() }.filter { it.isNotEmpty() }
        if (urls.isEmpty()) {
            return readCachedFile().orEmpty() to false
        }
        var lastError: Throwable? = null
        for (url in urls) {
            val result = runCatching {
                val req = Request.Builder().url(url).build()
                http.newCall(req).execute().use { resp ->
                    check(resp.isSuccessful) { "图标库加载失败 (${resp.code})" }
                    val body = resp.body?.string() ?: error("图标库返回为空")
                    parseCatalogJson(body)
                }
            }
            if (result.isSuccess) {
                val list = result.getOrThrow()
                if (list.isNotEmpty()) return list to true
            } else {
                lastError = result.exceptionOrNull()
            }
        }
        readCachedFile()?.let { if (it.isNotEmpty()) return it to false }
        throw (lastError ?: IllegalStateException("图标库加载失败"))
    }

    internal fun parseCatalogJson(raw: String): List<AccountLibraryIcon> {
        val catalog = json.decodeFromString(AccountIconCatalog.serializer(), raw)
        val seen = HashSet<String>()
        return catalog.icons.filter { icon ->
            icon.name.isNotBlank() && icon.url.isNotBlank() && seen.add(icon.url)
        }
    }

    private fun cacheFile(): File? = filesDir?.let { File(it, "account-icon-catalog.json") }

    private fun readCachedFile(requireFresh: Boolean = false, nowMs: Long = clockMs()): List<AccountLibraryIcon>? {
        val f = cacheFile() ?: return null
        if (!f.isFile || f.length() == 0L) return null
        if (requireFresh && nowMs - f.lastModified() >= catalogTtlMs) return null
        return runCatching { parseCatalogJson(f.readText()) }.getOrNull()
    }

    private fun writeBytesAtomic(target: File, content: ByteArray) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp.${System.nanoTime()}")
        try {
            tmp.writeBytes(content)
            if (!tmp.renameTo(target)) {
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    target.writeBytes(content)
                    tmp.delete()
                }
            }
        } catch (t: Throwable) {
            runCatching { tmp.delete() }
            throw t
        }
    }

    private fun writeTextAtomic(target: File, content: String) =
        writeBytesAtomic(target, content.toByteArray(Charsets.UTF_8))

    private fun writeCachedFile(icons: List<AccountLibraryIcon>, timestampMs: Long = clockMs()) {
        val f = cacheFile() ?: return
        runCatching {
            writeTextAtomic(f, json.encodeToString(AccountIconCatalog.serializer(), AccountIconCatalog(icons)))
            f.setLastModified(timestampMs)
        }
    }

    private fun sha256Short(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }
}
