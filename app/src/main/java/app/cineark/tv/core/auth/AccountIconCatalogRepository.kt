package app.cineark.tv.core.auth

import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.model.AccountAvatarPresets
import app.cineark.tv.core.auth.model.AccountIconCatalog
import app.cineark.tv.core.auth.model.AccountLibraryIcon
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.CoalescingTtlCache
import app.cineark.tv.core.data.cache.TimedValue
import app.cineark.tv.core.data.net.execute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    private val avatarHttp: OkHttpClient = http,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val catalogLoads = CoalescingTtlCache.inFlightOnly<List<AccountLibraryIcon>>()
    private val avatarLoads = CoalescingTtlCache.inFlightOnly<String>()
    private val cacheWrites = Mutex()
    @Volatile
    private var memoryCache: TimedValue<List<AccountLibraryIcon>>? = null

    suspend fun loadCatalog(forceRefresh: Boolean = false): List<AccountLibraryIcon> =
        catalogLoads.getOrLoad("catalog", forceRefresh) { isStale ->
            val cached = memoryCache ?: readCachedFile()
            if (!forceRefresh && cached != null && clockMs() - cached.storedAtMs in 0L until catalogTtlMs) {
                cacheWrites.withLock { if (!isStale()) memoryCache = cached }
                return@getOrLoad cached.value
            }

            val icons = try {
                fetchFromMirrors()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (cached != null && clockMs() - cached.storedAtMs in 0L until CachePolicy.ICON_CATALOG_HARD_TTL_MS) {
                    return@getOrLoad cached.value
                }
                throw e
            }
            if (icons.isEmpty()) {
                return@getOrLoad cached?.takeIf {
                    clockMs() - it.storedAtMs in 0L until CachePolicy.ICON_CATALOG_HARD_TTL_MS
                }?.value.orEmpty()
            }
            cacheWrites.withLock {
                if (!isStale()) {
                    val stamp = clockMs()
                    memoryCache = TimedValue(icons, stamp)
                    writeCachedFile(icons, stamp)
                }
            }
            icons
        }

    /** 将在线图标保存到 `filesDir/account-avatars/` 并返回补齐 `fileName` 的 [AccountAvatar.Library]；失败则保留原 `imageUrl`。 */
    suspend fun cacheLibraryAvatar(avatar: AccountAvatar.Library): AccountAvatar.Library {
        val dir = filesDir ?: return avatar
        val url = avatar.imageUrl.trim()
        if (url.isBlank()) return avatar
        return try {
            val savedName = avatarLoads.getOrLoad(url) {
                val avatarDir = File(dir, "account-avatars").apply { mkdirs() }
                val hash = sha256Short(url)
                val ext = url.substringBefore('?').substringAfterLast('.', "").lowercase()
                    .takeIf { it in setOf("png", "jpg", "jpeg", "webp", "svg") } ?: "png"
                val fileName = "icon_$hash.$ext"
                val outFile = File(avatarDir, fileName)
                if (!outFile.isFile || outFile.length() == 0L) {
                    val req = Request.Builder().url(url).build()
                    val bytes = avatarHttp.execute(req) { resp ->
                        check(resp.isSuccessful) { "HTTP ${resp.code}" }
                        val body = checkNotNull(resp.body)
                        val maxBytes = 4L * 1024 * 1024
                        check(body.contentLength() <= maxBytes && !body.source().request(maxBytes + 1)) { "invalid icon size" }
                        body.bytes().also { check(it.isNotEmpty()) }
                    }
                    writeBytesAtomic(outFile, bytes)
                }
                fileName
            }
            avatar.copy(fileName = savedName)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            avatar
        }
    }

    private suspend fun fetchFromMirrors(): List<AccountLibraryIcon> {
        val urls = catalogUrls.map { it.trim() }.filter { it.isNotEmpty() }
        if (urls.isEmpty()) return emptyList()
        var lastError: Exception? = null
        for (url in urls) {
            try {
                val req = Request.Builder().url(url).build()
                val list = http.execute(req) { resp ->
                    check(resp.isSuccessful) { "图标库加载失败 (${resp.code})" }
                    val body = resp.body?.string() ?: error("图标库返回为空")
                    parseCatalogJson(body)
                }
                if (list.isNotEmpty()) return list
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                lastError = e
            }
        }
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

    private fun readCachedFile(): TimedValue<List<AccountLibraryIcon>>? {
        val f = cacheFile() ?: return null
        if (!f.isFile || f.length() == 0L) return null
        val stamp = f.lastModified()
        if (clockMs() - stamp !in 0L until CachePolicy.ICON_CATALOG_HARD_TTL_MS) return null
        val icons = runCatching { parseCatalogJson(f.readText()) }.getOrNull() ?: return null
        return if (icons.isEmpty()) null else TimedValue(icons, stamp)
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
