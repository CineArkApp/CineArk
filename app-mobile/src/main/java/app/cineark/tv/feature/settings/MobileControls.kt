package app.cineark.tv.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import app.cineark.tv.core.settings.AppSettingsStore

@Composable
internal fun SettingsSectionScope.DeviceFocusRows(s: AppSettingsStore.Settings, store: AppSettingsStore?) = Unit

@Composable
internal fun SettingsSectionScope.DeviceSeekRows(s: AppSettingsStore.Settings, store: AppSettingsStore?) = Unit

@Composable
internal fun DeviceDisplaySettings(
    s: AppSettingsStore.Settings,
    store: AppSettingsStore?,
    accent: Color,
    onInspect: (SettingInspectorInfo) -> Unit,
    railFocus: FocusRequester,
) = Unit
