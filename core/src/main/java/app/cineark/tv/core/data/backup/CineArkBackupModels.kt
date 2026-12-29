package app.cineark.tv.core.data.backup

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

/** CineArk 自有便携备份根模型（JSON 明文或 GZIP 压缩）。 */
@Serializable
data class CineArkBackup(
    val format: String,
    val version: Int,
    val createdAtUtc: String,
    val appVersion: String,
    val accounts: List<BackupAccount> = emptyList(),
    val settings: Map<String, BackupSettingValue> = emptyMap(),
)

/** 备份的媒体服务器账号记录。 */
@Serializable
data class BackupAccount(
    val serverId: String,
    val userId: String = "",
    val name: String = "",
    val baseUrl: String,
    val accessToken: String = "",
    val serverType: String = "JELLYFIN",
    val lastUsed: Long = 0L,
    val username: String = "",
    val avatarTag: String = "",
    val avatarOverrideJson: String = "",
    val routesJson: String = "[]",
    val selectedUrl: String? = null,
    val defaultBaseUrl: String = "",
    val physicalServerId: String = "",
    val allowInsecureHttp: Boolean = false,
)

/** 带类型标签的轻量设置项值。 */
@Serializable
data class BackupSettingValue(
    val type: BackupSettingType,
    val value: JsonPrimitive? = null,
)

@Serializable
enum class BackupSettingType {
    NULL,
    BOOLEAN,
    INT,
    LONG,
    FLOAT,
    DOUBLE,
    STRING,
}
