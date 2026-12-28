package app.cineark.tv.feature.settings

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val backupTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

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
