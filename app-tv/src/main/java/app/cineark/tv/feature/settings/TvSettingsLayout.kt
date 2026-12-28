package app.cineark.tv.feature.settings

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkSettingsLayoutMode
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.adaptive.SettingsBackAction

@Composable
internal fun DeviceSettingsLayout(
    compactDetailOpen: Boolean,
    backAction: SettingsBackAction,
    onSelectCategory: (SettingsCategory) -> Unit,
    onCloseSubPage: () -> Unit,
    onBackToCategoryList: () -> Unit,
    profile: ArkUiProfile,
    layoutMode: ArkSettingsLayoutMode,
    selected: SettingsCategory,
    subPage: SettingsSubPage?,
    railFocusEnabled: Boolean,
    railFocusRequesters: Map<SettingsCategory, FocusRequester>,
    middleScrollState: ScrollState,
    settings: AppSettingsStore.Settings,
    inspector: SettingInspectorInfo,
    activeAccountLabel: String?,
    activeServerLabel: String?,
    tmdbStatus: String?,
    cacheStatus: String?,
    backupStatus: String?,
    updateStatus: String?,
    localBackupExists: Boolean,
    onBack: () -> Unit,
    onRailFocus: (SettingsCategory) -> Unit,
    onRailClick: (SettingsCategory) -> Unit,
    onMiddlePaneFocusChanged: (Boolean) -> Unit,
    middlePaneBody: @Composable () -> Unit,
) {
    SettingsMultiPaneLayout(
        profile, layoutMode, selected, subPage, railFocusEnabled, railFocusRequesters,
        middleScrollState, activeAccountLabel, activeServerLabel, onBack,
        onRailFocus, onRailClick, onMiddlePaneFocusChanged, middlePaneBody,
    ) {
        SettingsRightStage(
            category = selected, settings = settings, inspector = inspector,
            tmdbStatus = tmdbStatus, cacheStatus = cacheStatus,
            backupStatus = backupStatus, updateStatus = updateStatus,
            localBackupExists = localBackupExists, modifier = Modifier.width(244.dp),
        )
    }
}
