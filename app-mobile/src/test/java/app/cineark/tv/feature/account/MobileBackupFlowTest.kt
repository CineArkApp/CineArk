package app.cineark.tv.feature.account

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import app.cineark.tv.feature.settings.BACKUP_RESTORE_SOURCE
import app.cineark.tv.feature.settings.formatBackupTimestamp
import app.cineark.tv.feature.settings.formatBackupAppVersion
import app.cineark.tv.feature.settings.formatBackupPathDisplay

class MobileBackupFlowTest {

    @Test
    fun mobileBackupAlwaysUsesLocalFiles() {
        assertEquals("本地备份文件", BACKUP_RESTORE_SOURCE)
    }

    @Test
    fun mobileBackupUiFormattersNormalizeVersionsTimestampsAndPaths() {
        assertEquals("v0.1.5", formatBackupAppVersion("0.1.5"))
        assertEquals("v0.1.5", formatBackupAppVersion("v0.1.5"))
        assertEquals("V1.2.0", formatBackupAppVersion(" V1.2.0 "))
        assertEquals("未知", formatBackupAppVersion("   "))

        assertEquals(
            "2026-12-22 15:30",
            formatBackupTimestamp("2026-12-22T07:30:00Z", ZoneId.of("Asia/Shanghai")),
        )
        assertEquals("未知", formatBackupTimestamp("not-an-iso-timestamp"))
        assertEquals("未知", formatBackupTimestamp(""))

        assertEquals(
            "内部存储 / Download / CineArk_20261222_153000.json",
            formatBackupPathDisplay("内部存储 / Download", "CineArk_20261222_153000.json"),
        )
        assertEquals(
            "CineArk_20261222_153000.json",
            formatBackupPathDisplay("", "CineArk_20261222_153000.json"),
        )
    }
}
