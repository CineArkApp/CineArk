package app.cineark.tv.core.data.cache

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * 通用线程安全磁盘 LRU 文件缓存（带魔数校验、精确 TTL 过期与容量上限淘汰）。
 *
 * 单文件二进制格式：
 * - Bytes 0..3:  魔数 `CARK` (0x43 0x41 0x52 0x4B)
 * - Bytes 4..11: createdAtMs (int64 BE)
 * - Bytes 12..19: expiresAtMs (int64 BE)
 * - Bytes 20..:  payload
 */
class DiskLruFileCache(
    private val dir: File,
    private val maxBytes: Long,
    private val fileExt: String = "bin",
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val lock = Any()
    private data class Entry(val size: Long, val created: Long, val expires: Long)

    // 每个缓存目录由一个实例管理。首次写入或 prune 时从文件头恢复，之后按增量更新。
    private var index: LinkedHashMap<File, Entry>? = null
    private var indexedBytes = 0L

    fun get(key: String, maxPayloadBytes: Int = Int.MAX_VALUE): ByteArray? = synchronized(lock) {
        val file = fileFor(key)
        if (!file.isFile) {
            forgetLocked(file)
            return null
        }
        val size = file.length()
        if (size - HEADER_BYTES > maxPayloadBytes && size <= maxBytes) return null
        val now = clockMs()
        val parsed = runCatching {
            // 在分配内存前拒绝损坏或超限的文件，BIF 直接读到最终数组，避免扩容和整份复制。
            if (size !in HEADER_BYTES..maxBytes || size - HEADER_BYTES > Int.MAX_VALUE) return@runCatching null
            DataInputStream(FileInputStream(file).buffered()).use { input ->
                val magic = ByteArray(MAGIC.size)
                input.readFully(magic)
                if (!magic.contentEquals(MAGIC)) return@use null
                val createdAtMs = input.readLong()
                val expiresAtMs = input.readLong()
                if (now !in createdAtMs until expiresAtMs) return@use null
                ByteArray((size - HEADER_BYTES).toInt()).also { input.readFully(it) }
            }
        }.getOrNull()
        if (parsed == null) {
            deleteLocked(file)
            return null
        }
        runCatching { file.setLastModified(now) }
        index?.get(file) // 同步内存 LRU 的访问顺序
        return parsed
    }

    fun put(key: String, payload: ByteArray, ttlMs: Long): Unit = synchronized(lock) {
        if (ttlMs <= 0L || maxBytes <= HEADER_BYTES) return
        val entrySize = payload.size.toLong() + HEADER_BYTES
        if (entrySize > maxBytes) return
        val now = clockMs()
        val expiresAtMs = if (Long.MAX_VALUE - now < ttlMs) Long.MAX_VALUE else now + ttlMs
        runCatching {
            if (!dir.exists()) {
                index = null
                dir.mkdirs()
            }
            if (index == null) rebuildLocked(now)
            val hash = sha256Hex(key)
            val target = File(dir, "$hash.$fileExt")
            val tmp = File(dir, "$hash.tmp")
            DataOutputStream(FileOutputStream(tmp).buffered()).use { out ->
                out.write(MAGIC)
                out.writeLong(now)
                out.writeLong(expiresAtMs)
                out.write(payload)
                out.flush()
            }
            if (!tmp.renameTo(target)) {
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
            }
            target.setLastModified(now)
            forgetLocked(target)
            index?.put(target, Entry(entrySize, now, expiresAtMs))
            indexedBytes += entrySize
            evictIfNeededLocked(now)
        }.onFailure { index = null }
        Unit
    }

    fun remove(key: String): Unit = synchronized(lock) {
        deleteLocked(fileFor(key))
    }

    fun prune(): Unit = synchronized(lock) {
        val now = clockMs()
        rebuildLocked(now)
        evictIfNeededLocked(now)
    }

    fun clear(): Unit = synchronized(lock) {
        index = null
        if (!dir.isDirectory) return
        dir.listFiles()?.forEach { file ->
            if (file.isFile) runCatching { file.delete() }
        }
        Unit
    }

    fun totalBytes(): Long = synchronized(lock) {
        if (!dir.isDirectory) return 0L
        dir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L
    }

    private fun forgetLocked(file: File) {
        index?.remove(file)?.let { indexedBytes -= it.size }
    }

    private fun deleteLocked(file: File) {
        if (runCatching { file.delete() || !file.exists() }.getOrDefault(false)) forgetLocked(file)
        else index = null
    }

    private fun rebuildLocked(now: Long) {
        index = null
        indexedBytes = 0L
        val files = dir.listFiles() ?: return
        val entries = LinkedHashMap<File, Entry>(files.size, 0.75f, true)
        val byAccess = files.filter { it.isFile }.map { it to it.lastModified() }.sortedBy { it.second }
        for ((file, _) in byAccess) {
            if (file.name.endsWith(".tmp", ignoreCase = true)) {
                runCatching { file.delete() }
                continue
            }
            if (!file.name.endsWith(".$fileExt", ignoreCase = true)) continue
            val entry = readEntry(file)
            if (entry == null || now !in entry.created until entry.expires) {
                if (runCatching { file.delete() }.getOrDefault(false)) continue
            }
            val value = entry ?: Entry(file.length(), 0L, 0L)
            entries[file] = value
            indexedBytes += value.size
        }
        index = entries
    }

    private fun evictIfNeededLocked(now: Long) {
        val entries = index ?: return
        if (indexedBytes <= maxBytes) return
        // 优先删除已过期项，再按访问顺序淘汰。满容量时也无需再次扫描目录或读取文件头。
        for (expiredOnly in listOf(true, false)) {
            val iterator = entries.iterator()
            while (iterator.hasNext() && indexedBytes > maxBytes) {
                val (file, entry) = iterator.next()
                if (expiredOnly && now in entry.created until entry.expires) continue
                if (runCatching { file.delete() || !file.exists() }.getOrDefault(false)) {
                    iterator.remove()
                    indexedBytes -= entry.size
                }
            }
        }
    }

    private fun readEntry(file: File): Entry? = runCatching {
        val size = file.length()
        if (size !in HEADER_BYTES..maxBytes) return@runCatching null
        DataInputStream(FileInputStream(file).buffered()).use { input ->
            val magic = ByteArray(MAGIC.size)
            input.readFully(magic)
            if (!magic.contentEquals(MAGIC)) return@use null
            Entry(size, input.readLong(), input.readLong())
        }
    }.getOrNull()

    private fun fileFor(key: String): File = File(dir, "${sha256Hex(key)}.$fileExt")

    private fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        val chars = CharArray(digest.size * 2)
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            chars[i * 2] = HEX[v ushr 4]
            chars[i * 2 + 1] = HEX[v and 0x0F]
        }
        return String(chars)
    }

    companion object {
        private val MAGIC = byteArrayOf(0x43, 0x41, 0x52, 0x4B) // "CARK"
        private const val HEADER_BYTES = 20L
        private val HEX = "0123456789abcdef".toCharArray()
    }
}
