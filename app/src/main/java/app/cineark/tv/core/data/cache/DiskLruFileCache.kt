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

    fun get(key: String): ByteArray? = synchronized(lock) {
        val file = fileFor(key)
        if (!file.isFile) return null
        val now = clockMs()
        val parsed = runCatching {
            DataInputStream(FileInputStream(file).buffered()).use { input ->
                val magic = ByteArray(MAGIC.size)
                input.readFully(magic)
                if (!magic.contentEquals(MAGIC)) return@use null
                input.readLong() // createdAtMs
                val expiresAtMs = input.readLong()
                if (now >= expiresAtMs) return@use EXPIRED_SENTINEL
                input.readBytes()
            }
        }.getOrNull()
        if (parsed == null || parsed === EXPIRED_SENTINEL) {
            runCatching { file.delete() }
            return null
        }
        runCatching { file.setLastModified(now) }
        return parsed
    }

    fun put(key: String, payload: ByteArray, ttlMs: Long): Unit = synchronized(lock) {
        if (ttlMs <= 0L || maxBytes <= HEADER_BYTES) return
        val entrySize = payload.size.toLong() + HEADER_BYTES
        if (entrySize > maxBytes) return
        val now = clockMs()
        val expiresAtMs = if (Long.MAX_VALUE - now < ttlMs) Long.MAX_VALUE else now + ttlMs
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            val target = fileFor(key)
            val tmp = File(dir, "${sha256Hex(key)}.tmp")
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
        }
        evictIfNeededLocked(now)
    }

    fun remove(key: String): Unit = synchronized(lock) {
        runCatching { fileFor(key).delete() }
        Unit
    }

    fun prune(): Unit = synchronized(lock) {
        if (!dir.isDirectory) return
        val now = clockMs()
        val files = dir.listFiles() ?: return
        for (file in files) {
            if (!file.isFile) continue
            if (file.name.endsWith(".tmp", ignoreCase = true)) {
                runCatching { file.delete() }
                continue
            }
            if (!file.name.endsWith(".$fileExt", ignoreCase = true)) continue
            val valid = isHeaderValidAndUnexpired(file, now)
            if (!valid) {
                runCatching { file.delete() }
            }
        }
        evictIfNeededLocked(now)
    }

    fun clear(): Unit = synchronized(lock) {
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

    private fun evictIfNeededLocked(now: Long) {
        if (!dir.isDirectory) return
        val entries = dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".$fileExt", ignoreCase = true) }
            ?: return
        var total = entries.sumOf { it.length() }
        if (total <= maxBytes) return
        // 先剔除已过期或损坏文件
        val remaining = mutableListOf<File>()
        for (file in entries) {
            if (!isHeaderValidAndUnexpired(file, now)) {
                total -= file.length()
                runCatching { file.delete() }
            } else {
                remaining += file
            }
        }
        if (total <= maxBytes) return
        // 按 lastModified 升序淘汰最久未访问文件
        remaining.sortBy { it.lastModified() }
        for (file in remaining) {
            if (total <= maxBytes) break
            val len = file.length()
            if (runCatching { file.delete() }.getOrDefault(false)) {
                total -= len
            }
        }
    }

    private fun isHeaderValidAndUnexpired(file: File, now: Long): Boolean = runCatching {
        if (file.length() < HEADER_BYTES) return@runCatching false
        DataInputStream(FileInputStream(file).buffered()).use { input ->
            val magic = ByteArray(MAGIC.size)
            input.readFully(magic)
            if (!magic.contentEquals(MAGIC)) return@use false
            input.readLong() // createdAtMs
            val expiresAtMs = input.readLong()
            now < expiresAtMs
        }
    }.getOrDefault(false)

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
        private val EXPIRED_SENTINEL = ByteArray(0)
        private val HEX = "0123456789abcdef".toCharArray()
    }
}
