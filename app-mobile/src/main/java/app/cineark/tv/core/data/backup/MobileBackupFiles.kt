package app.cineark.tv.core.data.backup

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.content.edit
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal data class RecentBackup(
    val uri: Uri,
    val name: String,
    val location: String,
    val savedAt: Long,
    val accounts: Int,
    val settings: Int,
)

internal data class BackupPreview(val name: String, val data: BackupManager.RestoreData)

internal fun mobileBackupName(now: Date = Date()): String =
    "CineArk_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(now) + ".json"

// Document providers may omit SIZE or return an inaccurate value. Bound the stream itself.
internal fun InputStream.readMobileBackup(): ByteArray {
    val bytes = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        require(bytes.size() + count <= BackupManager.MAX_UPLOAD_BYTES) { "备份文件超过 4 MiB" }
        bytes.write(buffer, 0, count)
    }
    return bytes.toByteArray()
}

internal fun validateMobileBackup(bytes: ByteArray): BackupManager.RestoreData {
    val normalized = stripUtf8Bom(bytes)
    val data = BackupManager.decodeBackupBytes(normalized)
    require(data.accounts.isNotEmpty() || data.settings.isNotEmpty()) { "备份中没有账号或设置" }
    return data
}

private fun stripUtf8Bom(bytes: ByteArray): ByteArray =
    if (bytes.size >= 3 &&
        bytes[0] == 0xEF.toByte() &&
        bytes[1] == 0xBB.toByte() &&
        bytes[2] == 0xBF.toByte()
    ) {
        bytes.copyOfRange(3, bytes.size)
    } else {
        bytes
    }

internal fun formatDocumentLocation(
    authority: String,
    documentId: String?,
    providerLabel: String?,
): String {
    if (authority == "com.android.externalstorage.documents") {
        val id = documentId.orEmpty()
        val root = if (id.startsWith("primary:")) "内部存储" else "外部存储"
        val relative = id.substringAfter(':', "")
        val folder = relative.substringBeforeLast('/', "")
        return if (folder.isEmpty()) root else "$root / $folder"
    }
    val cleanLabel = providerLabel?.trim()?.takeIf { it.isNotEmpty() }
    if (cleanLabel != null) return cleanLabel
    return when {
        authority == "com.android.providers.downloads.documents" -> "下载"
        authority.startsWith("com.google.android.apps.docs.storage") -> "Google 云端硬盘"
        else -> "系统文件存储"
    }
}

/** Only user-selected documents and the old app-private backup. Call on Dispatchers.IO. */
internal class MobileBackupFiles(private val context: Context) {
    private val resolver get() = context.contentResolver
    private val prefs get() = context.getSharedPreferences("mobile_backup_history", Context.MODE_PRIVATE)
    private val legacy get() = BackupManager.defaultBackupFile(context)

    fun recent(): RecentBackup? {
        val uri = prefs.getString("uri", null)?.let(Uri::parse) ?: return null
        val name = prefs.getString("name", null).orEmpty()
        val savedAt = prefs.getLong("saved", 0)
        if (name.isBlank() || savedAt <= 0L) return null
        return RecentBackup(
            uri = uri,
            name = name,
            location = prefs.getString("location", null).orEmpty(),
            savedAt = savedAt,
            accounts = prefs.getInt("accounts", 0),
            settings = prefs.getInt("settings", 0),
        )
    }

    fun preview(uri: Uri): BackupPreview {
        require(uri.scheme == ContentResolver.SCHEME_CONTENT)
        val bytes = checkNotNull(resolver.openInputStream(uri)).use { it.readMobileBackup() }
        return BackupPreview(displayName(uri) ?: "所选备份文件", validateMobileBackup(bytes))
    }

    fun previewLegacy(): BackupPreview =
        BackupPreview(legacy.name, validateMobileBackup(legacy.inputStream().use { it.readMobileBackup() }))

    fun save(uri: Uri, proposedName: String, snapshot: String?): RecentBackup {
        require(uri.scheme == ContentResolver.SCHEME_CONTENT)
        // A null snapshot means "export old backup". Preserve the original bytes and timestamp.
        val bytes = snapshot?.toByteArray(Charsets.UTF_8) ?: legacy.inputStream().use { it.readMobileBackup() }
        val data = validateMobileBackup(bytes)
        checkNotNull(openForWrite(uri)).use { it.write(bytes) }
        val resolvedName = displayName(uri) ?: proposedName.ifBlank { mobileBackupName() }
        val entry = RecentBackup(
            uri = uri,
            name = resolvedName,
            location = location(uri),
            savedAt = System.currentTimeMillis(),
            accounts = data.accounts.size,
            settings = data.settings.size,
        )
        rememberExport(entry)
        return entry
    }

    private fun openForWrite(uri: Uri): OutputStream? =
        try {
            resolver.openOutputStream(uri, "wt")
        } catch (_: IllegalArgumentException) {
            resolver.openOutputStream(uri, "w")
        } catch (_: UnsupportedOperationException) {
            resolver.openOutputStream(uri, "w")
        }

    private fun displayName(uri: Uri): String? = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }

    private fun location(uri: Uri): String {
        val authority = uri.authority.orEmpty()
        val documentId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
        val providerLabel = runCatching {
            val pm = context.packageManager
            pm.resolveContentProvider(authority, 0)?.loadLabel(pm)?.toString()
        }.getOrNull()
        return formatDocumentLocation(authority, documentId, providerLabel)
    }

    private fun rememberExport(entry: RecentBackup) {
        val previous = recent()?.uri
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        // Some cloud providers only grant access for this session.
        runCatching { resolver.takePersistableUriPermission(entry.uri, read) }
        prefs.edit {
            putString("uri", entry.uri.toString())
            putString("name", entry.name)
            putString("location", entry.location)
            putLong("saved", entry.savedAt)
            putInt("accounts", entry.accounts)
            putInt("settings", entry.settings)
        }
        if (previous != null && previous != entry.uri) {
            runCatching { resolver.releasePersistableUriPermission(previous, read) }
        }
    }
}
