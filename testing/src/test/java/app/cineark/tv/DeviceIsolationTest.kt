package app.cineark.tv

import app.cineark.tv.core.clientPlatform
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceIsolationTest {
    @Test
    fun onlyThisDeviceImplementationsAreOnTheClasspath() {
        val tv = clientPlatform.isTv
        assertEquals(BuildConfig.VERSION_CODE, clientPlatform.versionCode)
        val baseId = if (tv) "app.cineark.tv" else "app.cineark.app"
        assertEquals(baseId, BuildConfig.APPLICATION_ID.removeSuffix(".debug"))
        assertEquals(if (tv) "tv" else "mobile", clientPlatform.flavorTag)

        val expectedDeviceKeys = if (tv) {
            setOf(
                "seek_step_ms",
                "seek_delay_sec",
                "card_glow_enabled",
                "card_border_breathing",
                "exp_unpin_focus",
                "auto_match_frame_rate",
                "refresh_rate_switch_delay_ms",
                "tv_auto_play_hero_trailer",
                "tv_server_library_layouts",
            )
        } else {
            setOf(
                "mobile_auto_enter_pip",
                "mobile_server_library_layouts",
            )
        }
        assertEquals(expectedDeviceKeys, clientPlatform.deviceSettingsSchema.keys)

        val tvClasses = listOf(
            "core.ui.theme.TvFocusKt", "core.ui.theme.TvButtonsAndCardsKt", "core.ui.theme.TvScrollAndBadgesKt",
            "core.ui.theme.TvOkLongPressController", "core.ui.theme.GlobalTvLongPressKeyGuard",
            "core.ui.theme.TvDeferredTextFieldKt", "feature.main.TvKeyState",
            "feature.account.QrLoginServer", "feature.account.QrAddRouteServer",
            "core.data.backup.BackupTransferServer", "feature.settings.BackupQrOverlayKt",
            "feature.settings.SettingsPreviewPaneKt", "feature.settings.TvControlsKt",
            "feature.settings.TvSettingsStore",
            "feature.home.TvDashboardTopBarKt", "feature.home.TvHistoryCardsKt",
            "feature.home.TvServerLibraryLayoutOverlayKt",
            "feature.account.TvAddAccountLayoutKt", "feature.account.TvEditProfileKt",
            "feature.player.PlayerBentoOsdPanelKt", "feature.player.PlayerOsdBottomBarKt",
            "feature.player.DisplayRefreshRateController", "feature.player.audio.SpdifMuxer",
        )
        val mobileClasses = listOf(
            "core.ui.theme.ArkSurfaceTokensKt", "core.ui.theme.ArkMobileControlsKt", "core.ui.theme.ArkCardDecorationsKt",
            "feature.home.DashboardMobileChromeKt", "feature.home.MobileNavigationKt",
            "feature.home.MobileServerLibraryLayoutKt",
            "feature.account.MobileAddAccountLayoutKt", "feature.account.MobileEditProfileKt",
            "feature.settings.MobileBackupFlowKt",
            "core.data.backup.MobileBackupFiles", "feature.player.MobilePlayerOsdOverlayKt",
            "feature.player.MobilePlayerSheetPanelKt", "feature.player.PlayerTouchGestureLayerKt",
            "feature.player.MobilePipSupportKt",
            "feature.settings.MobileSettingsStore",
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
