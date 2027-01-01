package app.cineark.tv.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import app.cineark.tv.core.ui.theme.TrackedFocusRequester

internal class DeviceBackup(
    val modalOpen: Boolean = false,
    val overlay: @Composable () -> Unit = {},
    val firstRowFocus: TrackedFocusRequester? = null,
    val pendingReturnFocus: () -> TrackedFocusRequester? = { null },
    val restoreFocusAfterModal: (suspend () -> Boolean)? = null,
    val rows: @Composable SettingsSectionScope.(Color) -> Unit,
)
