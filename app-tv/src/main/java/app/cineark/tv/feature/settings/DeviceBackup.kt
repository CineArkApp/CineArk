package app.cineark.tv.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

internal class DeviceBackup(
    val modalOpen: Boolean = false,
    val overlay: @Composable () -> Unit = {},
    val restoreFocusAfterModal: (suspend () -> Boolean)? = null,
    val rows: @Composable SettingsSectionScope.(Color) -> Unit,
)
