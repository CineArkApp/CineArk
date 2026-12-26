package app.cineark.tv.feature.account

import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import app.cineark.tv.feature.settings.shouldUseMobileDocumentBackup
import app.cineark.tv.feature.settings.resolveBackupRestoreSourceLabel
import app.cineark.tv.feature.settings.formatBackupTimestamp
import app.cineark.tv.feature.settings.formatBackupAppVersion
import app.cineark.tv.feature.settings.formatBackupPathDisplay

class MobileBackupFlowTest {

    @Test
    fun shouldUseMobileDocumentBackupSeparatesPhoneAndTabletFromTvAndDesktop() {
        val phonePortrait = resolveArkUiProfile(isTvDevice = false, windowWidthDp = 390, windowHeightDp = 844)
        val phoneLandscape = resolveArkUiProfile(isTvDevice = false, windowWidthDp = 844, windowHeightDp = 390)
        val tabletPortrait = resolveArkUiProfile(isTvDevice = false, windowWidthDp = 800, windowHeightDp = 1280)
        val tabletLandscape = resolveArkUiProfile(isTvDevice = false, windowWidthDp = 1280, windowHeightDp = 800)
        val tv = resolveArkUiProfile(isTvDevice = true, windowWidthDp = 960, windowHeightDp = 540)
        val desktopWide = resolveArkUiProfile(
            isTvDevice = false,
            isDesktopDevice = true,
            windowWidthDp = 1440,
            windowHeightDp = 900,
        )
        val desktopNarrow = resolveArkUiProfile(
            isTvDevice = false,
            isDesktopDevice = true,
            windowWidthDp = 500,
            windowHeightDp = 700,
        )

        assertTrue(shouldUseMobileDocumentBackup(phonePortrait))
        assertTrue(shouldUseMobileDocumentBackup(phoneLandscape))
        assertTrue(shouldUseMobileDocumentBackup(tabletPortrait))
        assertTrue(shouldUseMobileDocumentBackup(tabletLandscape))
        assertFalse(shouldUseMobileDocumentBackup(tv))
        assertFalse(shouldUseMobileDocumentBackup(desktopWide))
        assertFalse(shouldUseMobileDocumentBackup(desktopNarrow))

        assertEquals("本地备份文件", resolveBackupRestoreSourceLabel(phonePortrait))
        assertEquals("本地备份文件", resolveBackupRestoreSourceLabel(tabletLandscape))
        assertEquals("手机扫码上传", resolveBackupRestoreSourceLabel(tv))
        assertEquals("手机扫码上传", resolveBackupRestoreSourceLabel(desktopWide))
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
