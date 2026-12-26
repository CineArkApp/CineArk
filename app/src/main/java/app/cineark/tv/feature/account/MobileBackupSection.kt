package app.cineark.tv.feature.account

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkWarning
import java.time.Instant
import app.cineark.tv.feature.settings.SettingsDeckPalette
import app.cineark.tv.feature.settings.SettingsSectionScope

private val MobileBackupCardShape = RoundedCornerShape(14.dp)
private val MobileBackupBtnShape = RoundedCornerShape(10.dp)

@Composable
internal fun SettingsSectionScope.MobileBackupRows(
    actions: MobileBackupActions,
    hasLegacy: Boolean,
    accent: Color,
) {
    action(
        label = "导出备份",
        subtitle = "保存账号与设置",
        icon = Icons.Rounded.Save,
        description = "选择手机或网盘位置保存备份。",
        hint = "选择位置",
        onClick = actions.export,
    )
    action(
        label = "恢复备份",
        subtitle = "选择 JSON / GZ 备份文件",
        icon = Icons.Rounded.FolderOpen,
        description = "选择文件校验后恢复。",
        hint = "选择文件",
        onClick = actions.open,
    )
    actions.recent?.let { entry ->
        MobileBackupInfoCard(
            header = "最近备份",
            accent = accent,
            fileName = entry.name,
            details = buildList {
                add(formatBackupLocalTime(Instant.ofEpochMilli(entry.savedAt)))
                add("${entry.accounts} 账号 · ${entry.settings} 设置")
                if (entry.location.isNotBlank()) add(entry.location)
            },
            secondaryLabel = "分享",
            secondaryIcon = Icons.Rounded.Share,
            onSecondary = actions.share,
            primaryLabel = "恢复",
            primaryIcon = Icons.Rounded.Refresh,
            onPrimary = actions.restoreRecent,
        )
    }
    if (hasLegacy) {
        MobileBackupInfoCard(
            header = "旧版备份",
            accent = CineArkWarning,
            fileName = "cineark-backup.json",
            details = listOf("旧版目录备份，可导出或直接恢复"),
            secondaryLabel = "导出",
            secondaryIcon = Icons.Rounded.Save,
            onSecondary = actions.exportLegacy,
            primaryLabel = "恢复",
            primaryIcon = Icons.Rounded.FolderOpen,
            onPrimary = actions.restoreLegacy,
        )
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.Info,
            contentDescription = null,
            tint = SettingsDeckPalette.TextMuted,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = "含登录凭证，请妥善保管。",
            style = MaterialTheme.typography.bodySmall,
            color = SettingsDeckPalette.TextMuted,
        )
    }
}

@Composable
private fun MobileBackupInfoCard(
    header: String,
    accent: Color,
    fileName: String,
    details: List<String>,
    secondaryLabel: String,
    secondaryIcon: ImageVector,
    onSecondary: () -> Unit,
    primaryLabel: String,
    primaryIcon: ImageVector,
    onPrimary: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .clip(MobileBackupCardShape)
            .background(CineArkBg.copy(alpha = 0.62f))
            .border(1.dp, CineArkGlassBorder, MobileBackupCardShape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = header,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = accent,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Description,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = fileName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = SettingsDeckPalette.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            details.forEach { line ->
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodySmall,
                    color = SettingsDeckPalette.TextSecondary,
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MobileBackupCardButton(
                label = secondaryLabel,
                icon = secondaryIcon,
                accent = accent,
                primary = false,
                modifier = Modifier.weight(1f),
                onClick = onSecondary,
            )
            MobileBackupCardButton(
                label = primaryLabel,
                icon = primaryIcon,
                accent = accent,
                primary = true,
                modifier = Modifier.weight(1f),
                onClick = onPrimary,
            )
        }
    }
}

@Composable
private fun MobileBackupCardButton(
    label: String,
    icon: ImageVector,
    accent: Color,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg = if (primary) accent.copy(alpha = 0.18f) else CineArkGlassHighlight
    val borderColor = if (primary) accent.copy(alpha = 0.48f) else CineArkGlassBorder
    val fg = if (primary) accent else SettingsDeckPalette.TextPrimary
    Row(
        modifier = modifier
            .height(38.dp)
            .clip(MobileBackupBtnShape)
            .background(bg)
            .border(1.dp, borderColor, MobileBackupBtnShape)
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
