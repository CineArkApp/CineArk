package app.cineark.tv

import app.cineark.tv.core.clientPlatform
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceIsolationTest {
    @Test
    fun onlyThisDeviceImplementationsAreOnTheClasspath() {
        val tv = BuildConfig.IS_TV_FLAVOR
        assertEquals(tv, clientPlatform.isTv)
        assertEquals(BuildConfig.FLAVOR_TAG, clientPlatform.flavorTag)
        assertEquals(BuildConfig.VERSION_CODE, clientPlatform.versionCode)
        val baseId = if (tv) "app.cineark.tv" else "app.cineark.app"
        assertEquals(baseId, BuildConfig.APPLICATION_ID.removeSuffix(".debug"))
        assertEquals(if (tv) "tv" else "mobile", BuildConfig.FLAVOR_TAG)

        val tvClasses = listOf(
            "core.ui.theme.TvOkLongPressController", "core.ui.theme.GlobalTvLongPressKeyGuard",
            "core.ui.theme.TvDeferredTextFieldKt", "feature.main.TvKeyState",
            "feature.account.QrLoginServer", "feature.account.QrAddRouteServer",
            "core.data.backup.BackupTransferServer", "feature.settings.BackupQrOverlayKt",
            "feature.settings.SettingsPreviewPaneKt", "feature.settings.TvControlsKt",
            "feature.home.TvDashboardTopBarKt", "feature.home.TvHistoryCardsKt",
            "feature.player.PlayerBentoOsdPanelKt", "feature.player.PlayerOsdBottomBarKt",
            "feature.player.DisplayRefreshRateController", "feature.player.audio.SpdifMuxer",
        )
        val mobileClasses = listOf(
            "feature.home.DashboardMobileChromeKt", "feature.home.MobileHistoryListCardKt",
            "feature.account.MobileAddAccountLayoutKt", "feature.settings.MobileBackupFlowKt",
            "core.data.backup.MobileBackupFiles", "feature.player.MobilePlayerOsdOverlayKt",
            "feature.player.MobilePlayerSheetPanelKt", "feature.player.PlayerTouchGestureLayerKt",
        )
        for (name in tvClasses + mobileClasses) {
            val present = try {
                Class.forName("app.cineark.tv.$name", false, javaClass.classLoader)
                true
            } catch (_: ClassNotFoundException) {
                false
            }
            assertEquals(name, if (name in tvClasses) tv else !tv, present)
        }
    }
}
