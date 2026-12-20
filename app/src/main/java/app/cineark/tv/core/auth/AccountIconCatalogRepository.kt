package app.cineark.tv.core.auth

import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.model.AccountAvatarPresets
import app.cineark.tv.core.auth.model.AccountIconCatalog
import app.cineark.tv.core.auth.model.AccountLibraryIcon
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
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    @Volatile
    private var memoryCache: List<AccountLibraryIcon>? = null

    suspend fun loadCatalog(forceRefresh: Boolean = false): List<AccountLibraryIcon> {
        if (!forceRefresh) {
            memoryCache?.let { if (it.isNotEmpty()) return it }
            readCachedFile()?.let { cached ->
                if (cached.isNotEmpty()) {
                    memoryCache = cached
                    return cached
                }
            }
        }
        return mutex.withLock {
            if (!forceRefresh) {
                memoryCache?.let { if (it.isNotEmpty()) return@withLock it }
            }
            val loaded = withContext(Dispatchers.IO) { fetchFromMirrors() }
            memoryCache = loaded
            if (loaded.isNotEmpty()) {
                writeCachedFile(loaded)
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
                        outFile.writeBytes(bytes)
                    }
                }
                avatar.copy(fileName = fileName)
            }.getOrDefault(avatar)
        }
    }

    private fun fetchFromMirrors(): List<AccountLibraryIcon> {
        val urls = catalogUrls.map { it.trim() }.filter { it.isNotEmpty() }
        if (urls.isEmpty()) {
            return readCachedFile().orEmpty()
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
                if (list.isNotEmpty()) return list
            } else {
                lastError = result.exceptionOrNull()
            }
        }
        readCachedFile()?.let { if (it.isNotEmpty()) return it }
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

    private fun readCachedFile(): List<AccountLibraryIcon>? {
        val f = cacheFile() ?: return null
        if (!f.isFile || f.length() == 0L) return null
        return runCatching { parseCatalogJson(f.readText()) }.getOrNull()
    }

    private fun writeCachedFile(icons: List<AccountLibraryIcon>) {
        val f = cacheFile() ?: return
        runCatching {
            f.parentFile?.mkdirs()
            f.writeText(json.encodeToString(AccountIconCatalog.serializer(), AccountIconCatalog(icons)))
        }
    }

    private fun sha256Short(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }
}
