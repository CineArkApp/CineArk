package app.cineark.tv.feature.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.cineark.tv.core.data.backup.BackupManager

@Composable
internal fun rememberDeviceBackup(
    onExportBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    onProvideExportSnapshot: (suspend () -> String)?,
    onConfirmRestoreData: (suspend (BackupManager.RestoreData) -> Result<BackupManager.BackupResult>)?,
    localBackupExists: Boolean,
): DeviceBackup {
    var activeBackupQrMode by remember { mutableStateOf<BackupQrMode?>(null) }
    return DeviceBackup(
        modalOpen = activeBackupQrMode != null,
        overlay = {
            val qrMode = activeBackupQrMode
            if (qrMode != null && onConfirmRestoreData != null) {
                BackupQrOverlay(
                    mode = qrMode,
                    onProvideExportSnapshot = onProvideExportSnapshot ?: { "" },
                    onConfirmRestoreData = onConfirmRestoreData,
                    onLocalRestoreFallback = { activeBackupQrMode = null; onRestoreBackup() },
                    localBackupExists = localBackupExists,
                    onDismiss = { activeBackupQrMode = null },
                )
            }
        },
    ) {
        Action(
            label = "扫码导出备份",
            subtitle = "局域网扫码下载到手机",
            icon = Icons.Rounded.QrCode2,
            description = "同一局域网下扫码下载备份文件。",
            hint = "展开二维码",
            onClick = {
                if (onProvideExportSnapshot != null && onConfirmRestoreData != null) {
                    activeBackupQrMode = BackupQrMode.EXPORT
                } else onExportBackup()
            },
        )
        Action(
            label = "扫码恢复备份",
            subtitle = "局域网扫码上传，电视确认后生效",
            icon = Icons.Rounded.UploadFile,
            description = "上传后需在电视上确认才会覆盖。",
            hint = "展开二维码",
            onClick = {
                if (onConfirmRestoreData != null) activeBackupQrMode = BackupQrMode.RESTORE else onRestoreBackup()
            },
        )
        Action(
            label = "导出到本机",
            subtitle = "保存到本机备份目录",
            icon = Icons.Rounded.Save,
            description = "将账号与设置导出到本机。",
            hint = "立即导出",
            onClick = onExportBackup,
        )
        Action(
            label = "从本机恢复",
            subtitle = "从本机备份文件恢复",
            icon = Icons.Rounded.FolderOpen,
            statusTag = if (localBackupExists) "已有备份" else "无文件",
            statusHighlight = localBackupExists,
            description = "包含账号登录信息，请妥善保管。",
            valueBadge = if (localBackupExists) "已有本机文件" else "无本机文件",
            hint = "立即恢复",
            onClick = onRestoreBackup,
        )
    }
}
