package app.cineark.tv.feature.settings

import androidx.compose.runtime.Composable
import app.cineark.tv.core.data.backup.BackupManager

@Composable
internal fun rememberDeviceBackup(
    onExportBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    onProvideExportSnapshot: (suspend () -> String)?,
    onConfirmRestoreData: (suspend (BackupManager.RestoreData) -> Result<BackupManager.BackupResult>)?,
    localBackupExists: Boolean,
): DeviceBackup {
    val actions = rememberMobileBackupActions(onConfirmRestoreData, onProvideExportSnapshot)
    return DeviceBackup { accent -> MobileBackupRows(actions, localBackupExists, accent) }
}
