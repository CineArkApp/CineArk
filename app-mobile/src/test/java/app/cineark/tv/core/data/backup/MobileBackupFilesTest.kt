package app.cineark.tv.core.data.backup

import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Date
import java.util.zip.GZIPOutputStream

class MobileBackupFilesTest {

    private fun sampleSnapshotJson(): String {
        val accounts = listOf(
            ServerAccount(
                id = 1L,
                serverId = "srv-mobile-1",
                userId = "user-1",
                name = "家庭影院",
                baseUrl = "https://nas.example.com",
                accessToken = "token-123",
                type = ServerType.JELLYFIN,
                lastUsed = 1700000000000L,
                username = "alice",
            ),
        )
        val settings = mapOf<String, Any?>(
            "danmaku_enabled" to true,
            "seek_delay_sec" to 2,
        )
        return BackupManager.encodeSnapshot(
            accounts = accounts,
            prefsMap = settings,
            appVersion = "0.1.5",
            createdAtUtc = "2026-12-22T07:30:00Z",
        )
    }

    @Test
    fun mobileBackupNameFormatsTimestampedJsonName() {
        val name = mobileBackupName(Date(1700000000000L))
        assertTrue("Unexpected backup filename: $name", Regex("""^CineArk_\d{8}_\d{6}\.json$""").matches(name))
    }

    @Test
    fun readMobileBackupBoundsStreamAtMaxUploadBytes() {
        val sample = "hello".toByteArray(Charsets.UTF_8)
        assertEquals("hello", ByteArrayInputStream(sample).readMobileBackup().toString(Charsets.UTF_8))

        val exactLimit = ByteArray(BackupManager.MAX_UPLOAD_BYTES)
        assertEquals(BackupManager.MAX_UPLOAD_BYTES, ByteArrayInputStream(exactLimit).readMobileBackup().size)

        val overLimit = ByteArray(BackupManager.MAX_UPLOAD_BYTES + 1)
        try {
            ByteArrayInputStream(overLimit).readMobileBackup()
            fail("Expected IllegalArgumentException for oversized backup stream")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }

    @Test
    fun validateMobileBackupSupportsPlainJsonUtf8BomAndGzip() {
        val jsonBytes = sampleSnapshotJson().toByteArray(Charsets.UTF_8)
        val plain = validateMobileBackup(jsonBytes)
        assertEquals(1, plain.accounts.size)
        assertEquals(mapOf("danmaku_enabled" to true), plain.settings)
        assertEquals("0.1.5", plain.createdByAppVersion)

        val bomBytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + jsonBytes
        val fromBom = validateMobileBackup(bomBytes)
        assertEquals("srv-mobile-1", fromBom.accounts[0].serverId)

        val gzBytes = ByteArrayOutputStream().also { baos ->
            GZIPOutputStream(baos).use { it.write(jsonBytes) }
        }.toByteArray()
        val fromGz = validateMobileBackup(gzBytes)
        assertEquals(1, fromGz.accounts.size)
        assertEquals(true, fromGz.settings["danmaku_enabled"])
    }

    @Test
    fun validateMobileBackupRejectsEmptyAndCorruptedInputs() {
        val emptySnapshot = BackupManager.encodeSnapshot(
            accounts = emptyList(),
            prefsMap = emptyMap(),
            appVersion = "0.1.5",
            createdAtUtc = "2026-12-22T07:30:00Z",
        ).toByteArray(Charsets.UTF_8)
        try {
            validateMobileBackup(emptySnapshot)
            fail("Expected IllegalArgumentException for backup without accounts or settings")
        } catch (_: IllegalArgumentException) {
            // Expected
        }

        try {
            validateMobileBackup("""{"format":"wrong","version":1}""".toByteArray(Charsets.UTF_8))
            fail("Expected IllegalArgumentException for unknown backup format")
        } catch (_: IllegalArgumentException) {
            // Expected
        }

        val brokenGzip = byteArrayOf(0x1F.toByte(), 0x8B.toByte(), 0x08, 0x00, 0xFF.toByte())
        try {
            validateMobileBackup(brokenGzip)
            fail("Expected IOException for truncated gzip backup")
        } catch (_: IOException) {
            // Expected
        }
    }

    @Test
    fun formatDocumentLocationHandlesExternalDownloadsCloudAndFallbacks() {
        assertEquals(
            "内部存储 / Download",
            formatDocumentLocation(
                authority = "com.android.externalstorage.documents",
                documentId = "primary:Download/CineArk_20261222_153000.json",
                providerLabel = "内部存储",
            ),
        )
        assertEquals(
            "内部存储 / Backups/CineArk",
            formatDocumentLocation(
                authority = "com.android.externalstorage.documents",
                documentId = "primary:Backups/CineArk/CineArk_20261222_153000.json",
                providerLabel = null,
            ),
        )
        assertEquals(
            "内部存储",
            formatDocumentLocation(
                authority = "com.android.externalstorage.documents",
                documentId = "primary:CineArk_20261222_153000.json",
                providerLabel = null,
            ),
        )
        assertEquals(
            "外部存储 / Download",
            formatDocumentLocation(
                authority = "com.android.externalstorage.documents",
                documentId = "1A2B-3C4D:Download/CineArk_20261222_153000.json",
                providerLabel = null,
            ),
        )
        assertEquals(
            "下载",
            formatDocumentLocation(
                authority = "com.android.providers.downloads.documents",
                documentId = "msf:1042",
                providerLabel = null,
            ),
        )
        assertEquals(
            "Downloads",
            formatDocumentLocation(
                authority = "com.android.providers.downloads.documents",
                documentId = "msf:1042",
                providerLabel = "Downloads",
            ),
        )
        assertEquals(
            "Google 云端硬盘",
            formatDocumentLocation(
                authority = "com.google.android.apps.docs.storage",
                documentId = "enc:opaque",
                providerLabel = null,
            ),
        )
        assertEquals(
            "坚果云",
            formatDocumentLocation(
                authority = "nutstore.android.provider",
                documentId = "doc-1",
                providerLabel = "坚果云",
            ),
        )
        assertEquals(
            "系统文件存储",
            formatDocumentLocation(
                authority = "com.unknown.cloud.provider",
                documentId = "doc-1",
                providerLabel = "   ",
            ),
        )
    }
}
