package app.cineark.tv.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkSuccess
import app.cineark.tv.core.ui.theme.CineArkSurfaceElevated
import app.cineark.tv.core.ui.theme.CineArkTextBody
import app.cineark.tv.core.ui.theme.CineArkWarning
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val backupTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
private val MobileBackupDialogShape = RoundedCornerShape(20.dp)
private val MobileBackupMetaShape = RoundedCornerShape(12.dp)

internal fun formatBackupLocalTime(instant: Instant, zoneId: ZoneId = ZoneId.systemDefault()): String =
    backupTime.format(instant.atZone(zoneId))

internal fun formatBackupTimestamp(utcIso: String, zoneId: ZoneId = ZoneId.systemDefault()): String =
    runCatching { formatBackupLocalTime(Instant.parse(utcIso), zoneId) }.getOrDefault("未知")

internal fun formatBackupAppVersion(raw: String): String {
    val trimmed = raw.trim()
    return when {
        trimmed.isEmpty() -> "未知"
        trimmed.startsWith("v", ignoreCase = true) -> trimmed
        else -> "v$trimmed"
    }
}

internal fun formatBackupPathDisplay(location: String, name: String): String =
    if (location.isBlank()) name else "$location / $name"

@Composable
internal fun MobileBackupDialog(
    prompt: BackupPrompt,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val canDismiss = prompt !is BackupPrompt.Busy
    AlertDialog(
        onDismissRequest = { if (canDismiss) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = canDismiss,
            dismissOnClickOutside = canDismiss,
        ),
        shape = MobileBackupDialogShape,
        containerColor = CineArkSurfaceElevated,
        titleContentColor = SettingsDeckPalette.TextPrimary,
        textContentColor = CineArkTextBody,
        title = when (prompt) {
            is BackupPrompt.Busy -> null
            is BackupPrompt.Exported -> {
                {
                    DialogTitleRow(
                        title = "备份成功",
                        icon = Icons.Rounded.CheckCircle,
                        iconTint = CineArkSuccess,
                    )
                }
            }
            is BackupPrompt.Share -> {
                {
                    DialogTitleRow(
                        title = "分享备份文件？",
                        icon = Icons.Rounded.Warning,
                        iconTint = CineArkWarning,
                    )
                }
            }
            is BackupPrompt.Restore -> {
                { Text("恢复备份", fontWeight = FontWeight.SemiBold) }
            }
            is BackupPrompt.Notice -> {
                {
                    if (prompt.title == "恢复成功") {
                        DialogTitleRow(
                            title = prompt.title,
                            icon = Icons.Rounded.CheckCircle,
                            iconTint = CineArkSuccess,
                        )
                    } else {
                        Text(prompt.title, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        },
        text = {
            when (prompt) {
                is BackupPrompt.Busy -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.padding(vertical = 4.dp),
                    ) {
                        CircularProgressIndicator(
                            color = CineArkPrimary,
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp,
                        )
                        Text(
                            text = prompt.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = SettingsDeckPalette.TextPrimary,
                        )
                    }
                }
                is BackupPrompt.Notice -> {
                    Text(
                        text = prompt.message,
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = CineArkTextBody,
                    )
                }
                is BackupPrompt.Exported -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "已备份 ${prompt.entry.accounts} 个账号、${prompt.entry.settings} 项设置",
                            style = MaterialTheme.typography.bodyMedium,
                            color = CineArkTextBody,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MobileBackupMetaShape)
                                .background(CineArkBg.copy(alpha = 0.72f))
                                .border(1.dp, CineArkGlassBorder, MobileBackupMetaShape)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = formatBackupPathDisplay(prompt.entry.location, prompt.entry.name),
                                style = MaterialTheme.typography.bodySmall,
                                color = SettingsDeckPalette.TextPrimary,
                            )
                        }
                    }
                }
                is BackupPrompt.Share -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = prompt.entry.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = SettingsDeckPalette.TextPrimary,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MobileBackupMetaShape)
                                .background(CineArkWarning.copy(alpha = 0.12f))
                                .border(1.dp, CineArkWarning.copy(alpha = 0.35f), MobileBackupMetaShape)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = "备份文件包含明文登录凭证，接收者可能直接访问你的媒体服务器。请仅发送到本人设备或可信网盘。",
                                style = MaterialTheme.typography.bodySmall,
                                color = CineArkWarning,
                            )
                        }
                    }
                }
                is BackupPrompt.Restore -> {
                    val data = prompt.preview.data
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MobileBackupMetaShape)
                                .background(CineArkBg.copy(alpha = 0.72f))
                                .border(1.dp, CineArkGlassBorder, MobileBackupMetaShape)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            BackupMetaRow("文件名称", prompt.preview.name)
                            BackupMetaRow("备份时间", formatBackupTimestamp(data.createdAtUtc))
                            BackupMetaRow("应用版本", formatBackupAppVersion(data.createdByAppVersion))
                            BackupMetaRow("服务器账号", "${data.accounts.size} 个")
                            BackupMetaRow("应用设置", "${data.settings.size} 项")
                        }
                        Text(
                            text = "将更新相同服务器的账号和已有设置，保留其他现有账号。请确认文件来源可信。",
                            style = MaterialTheme.typography.bodySmall,
                            color = SettingsDeckPalette.TextSecondary,
                        )
                    }
                }
            }
        },
        confirmButton = {
            val confirmLabel = when (prompt) {
                is BackupPrompt.Busy -> null
                is BackupPrompt.Notice -> "知道了"
                is BackupPrompt.Exported -> "分享备份"
                is BackupPrompt.Share -> "继续分享"
                is BackupPrompt.Restore -> "确认恢复"
            }
            if (confirmLabel != null) {
                TextButton(onClick = onConfirm) {
                    Text(
                        text = confirmLabel,
                        color = CineArkPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        },
        dismissButton = {
            if (prompt !is BackupPrompt.Busy && prompt !is BackupPrompt.Notice) {
                TextButton(onClick = onDismiss) {
                    Text(
                        text = if (prompt is BackupPrompt.Exported) "完成" else "取消",
                        color = SettingsDeckPalette.TextSecondary,
                    )
                }
            }
        },
    )
}

@Composable
private fun DialogTitleRow(
    title: String,
    icon: ImageVector,
    iconTint: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(22.dp),
        )
        Text(text = title, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun BackupMetaRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = SettingsDeckPalette.TextMuted,
            maxLines = 1,
        )
        Text(
            text = value,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = SettingsDeckPalette.TextPrimary,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
