package app.cineark.tv.core.data.backup

import android.content.Context
import android.content.SharedPreferences
import app.cineark.tv.core.clientPlatform
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.commitChecked
import app.cineark.tv.core.settings.AppSettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.TimeZone
import java.util.zip.GZIPInputStream

/**
 * 账号与设置备份管理器。
 *
 * 导出/恢复范围：
 * - `auth.db` 的 `server_account` 表（服务器地址、访问令牌、用户名、头像配置与多线路）
 * - `cineark_settings` SharedPreferences（播放、弹幕、界面与元数据设置）
 */
object BackupManager {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    const val BACKUP_FORMAT = "cineark.backup"
    const val BACKUP_VERSION = 1
    const val SETTINGS_PREF_NAME = "cineark_settings"
    const val DEFAULT_FILE_NAME = "cineark-backup.json"
    const val MAX_UPLOAD_BYTES = 4 * 1024 * 1024
    const val MAX_DECOMPRESSED_BYTES = 16 * 1024 * 1024
    private val restoreMutex = Mutex()

    data class BackupResult(
        val filePath: String,
        val accountCount: Int,
        val settingCount: Int,
    )

    data class RestoreData(
        val accounts: List<ServerAccount>,
        val settings: Map<String, Any?>,
        val createdAtUtc: String = "",
        val createdByAppVersion: String = "",
    )

    fun defaultBackupFile(ctx: Context): File {
        val baseDir = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        return File(File(baseDir, "backups"), DEFAULT_FILE_NAME)
    }

    /** 将账号列表与设置项编码为 CineArk 备份 JSON。 */
    fun encodeSnapshot(
        accounts: List<ServerAccount>,
        prefsMap: Map<String, Any?>,
        appVersion: String = clientPlatform.versionName,
        createdAtUtc: String = utcNowIso(),
    ): String {
        val backupAccounts = accounts.map { acc ->
            BackupAccount(
                serverId = acc.serverId,
                physicalServerId = acc.physicalServerId,
                userId = acc.userId,
                name = acc.name,
                baseUrl = acc.baseUrl,
                accessToken = acc.accessToken,
                serverType = acc.type.name,
                lastUsed = acc.lastUsed,
                username = acc.username,
                avatarTag = acc.avatarTag,
                avatarOverrideJson = acc.avatarOverrideJson,
                routesJson = acc.routesJson,
                selectedUrl = acc.selectedUrl,
                defaultBaseUrl = acc.defaultBaseUrl,
                allowInsecureHttp = acc.allowInsecureHttp,
            )
        }
        val settings = AppSettingsStore.deviceSettings(prefsMap).entries.associate { (k, v) -> k to toSettingValue(v) }
        val payload = CineArkBackup(
            format = BACKUP_FORMAT,
            version = BACKUP_VERSION,
            createdAtUtc = createdAtUtc,
            appVersion = appVersion,
            accounts = backupAccounts,
            settings = settings,
        )
        return json.encodeToString(payload)
    }

    /** 解析 CineArk 备份 JSON。 */
    fun decodeSnapshot(rawJson: String): RestoreData {
        val backup = json.decodeFromString(CineArkBackup.serializer(), rawJson)
        require(backup.format == BACKUP_FORMAT) { "不支持的备份格式：${backup.format}" }
        require(backup.version == BACKUP_VERSION) { "不支持的备份版本：${backup.version}" }
        val accounts = backup.accounts.map { entry ->
            val serverId = entry.serverId.trim()
            val baseUrl = entry.baseUrl.trim()
            val type = runCatching { ServerType.valueOf(entry.serverType.uppercase(Locale.US)) }
                .getOrNull() ?: throw IllegalArgumentException("备份账号服务器类型无效")
            ServerAccount(
                serverId = serverId,
                physicalServerId = entry.physicalServerId,
                userId = entry.userId,
                name = entry.name.ifBlank { baseUrl },
                baseUrl = baseUrl,
                accessToken = entry.accessToken,
                type = type,
                lastUsed = if (entry.lastUsed > 0L) entry.lastUsed else System.currentTimeMillis(),
                username = entry.username,
                avatarTag = entry.avatarTag,
                avatarOverrideJson = entry.avatarOverrideJson,
                routesJson = entry.routesJson.ifBlank { "[]" },
                selectedUrl = entry.selectedUrl?.takeIf { it.isNotBlank() },
                defaultBaseUrl = entry.defaultBaseUrl.ifBlank { baseUrl },
                allowInsecureHttp = entry.allowInsecureHttp,
            )
        }
        validateAccounts(accounts)
        val settings = backup.settings.filterKeys { AppSettingsStore.supportsSetting(it) }.mapValues { (key, v) ->
            requireNotNull(fromSettingValue(v)) { "备份设置值无效：$key" }
        }
        validateSettings(settings)
        return RestoreData(
            accounts = accounts,
            settings = AppSettingsStore.deviceSettings(settings),
            createdAtUtc = backup.createdAtUtc,
            createdByAppVersion = backup.appVersion,
        )
    }

    /** 解析上传字节（自动兼容明文 UTF-8 JSON 与 GZIP 压缩文件）。 */
    fun decodeBackupBytes(rawBytes: ByteArray): RestoreData {
        require(rawBytes.isNotEmpty()) { "备份文件为空" }
        require(rawBytes.size <= MAX_UPLOAD_BYTES) { "备份文件超过 4 MiB" }
        val text = if (isGzip(rawBytes)) {
            GZIPInputStream(ByteArrayInputStream(rawBytes)).use { gz ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = gz.read(buf)
                    if (read <= 0) break
                    total += read
                    require(total <= MAX_DECOMPRESSED_BYTES) { "解压后的备份超过 16 MiB" }
                    out.write(buf, 0, read)
                }
                out.toString(Charsets.UTF_8.name())
            }
        } else {
            rawBytes.toString(Charsets.UTF_8)
        }
        return decodeSnapshot(text)
    }

    private fun isGzip(bytes: ByteArray): Boolean =
        bytes.size >= 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()

    suspend fun exportSnapshotJson(ctx: Context, dao: ServerAccountDao): Pair<String, BackupResult> =
        withContext(Dispatchers.IO) {
            val accounts = dao.all()
            val prefs = ctx.getSharedPreferences(SETTINGS_PREF_NAME, Context.MODE_PRIVATE)
            val allPrefs = AppSettingsStore.deviceSettings(prefs.all)
            val payload = encodeSnapshot(accounts, allPrefs)
            val result = BackupResult(
                filePath = defaultBackupFile(ctx).absolutePath,
                accountCount = accounts.size,
                settingCount = allPrefs.size,
            )
            payload to result
        }

    suspend fun exportToDisk(ctx: Context, dao: ServerAccountDao): BackupResult = withContext(Dispatchers.IO) {
        val (payload, res) = exportSnapshotJson(ctx, dao)
        val file = defaultBackupFile(ctx)
        file.parentFile?.mkdirs()
        file.writeText(payload)
        res.copy(filePath = file.absolutePath)
    }

    /** 在用户确认后将 [RestoreData] 写入数据库与 SharedPreferences。 */
    suspend fun applyRestoreData(
        ctx: Context,
        dao: ServerAccountDao,
        data: RestoreData,
        sourceLabel: String = defaultBackupFile(ctx).absolutePath,
    ): BackupResult = withContext(Dispatchers.IO) {
        val accounts = data.accounts.toList()
        validateAccounts(accounts)
        val settings = AppSettingsStore.deviceSettings(data.settings.toMap())
        validateSettings(settings)
        val prefs = ctx.getSharedPreferences(SETTINGS_PREF_NAME, Context.MODE_PRIVATE)
        restoreMutex.withLock {
            // 写入开始后不在两种存储之间响应取消，避免只恢复其中一部分。
            withContext(NonCancellable) {
                restoreValidated(dao, accounts, settings, prefs)
                app.cineark.tv.feature.server.syncCleartextPolicyForAccounts(dao.all())
            }
        }
        BackupResult(
            filePath = sourceLabel,
            accountCount = accounts.size,
            settingCount = settings.size,
        )
    }

    suspend fun restoreFromDisk(ctx: Context, dao: ServerAccountDao): BackupResult = withContext(Dispatchers.IO) {
        val file = defaultBackupFile(ctx)
        check(file.exists()) { "未找到备份文件：${file.absolutePath}" }
        val data = decodeBackupBytes(file.readBytes())
        applyRestoreData(ctx, dao, data, file.absolutePath)
    }

    private fun validateAccounts(accounts: List<ServerAccount>) {
        val ids = mutableSetOf<String>()
        for (account in accounts) {
            val id = account.serverId.trim()
            require(id.isNotEmpty() && ids.add(id) && account.userId.isNotBlank() &&
                account.accessToken.isNotBlank() && account.baseUrl.toHttpUrlOrNull() != null &&
                (account.defaultBaseUrl.isBlank() || account.defaultBaseUrl.toHttpUrlOrNull() != null) &&
                (account.selectedUrl == null || account.selectedUrl.toHttpUrlOrNull() != null)
            ) { "备份账号信息无效或重复" }
        }
    }

    private fun validateSettings(values: Map<String, Any?>) {
        AppSettingsStore.decodeSettings(values, strict = true)
        val deviceSchema = clientPlatform.deviceSettingsSchema
        for ((key, value) in values) {
            if (key in deviceSchema.keys) {
                deviceSchema.validate(key, value)
            }
            require(value is Boolean || value is Int || value is Long || value is String ||
                (value is Float && value.isFinite())) { "不支持的备份设置值：$key" }
        }
    }

    private suspend fun restoreValidated(
        dao: ServerAccountDao,
        accounts: List<ServerAccount>,
        settings: Map<String, Any?>,
        prefs: SharedPreferences,
    ) {
        val previous = prefs.all
        var attempted = false
        try {
            dao.restoreAccounts(accounts) { localIds ->
                val restored = remapLibraryLayouts(settings, previous, localIds)
                if (restored.isNotEmpty()) {
                    attempted = true
                    commitPrefs(prefs, restored)
                }
            }
        } catch (failure: Throwable) {
            // commit 返回 false 时内存也可能已经变更。仅还原本次触及的键。
            if (attempted) {
                runCatching { commitPrefs(prefs, settings.keys.associateWith { previous[it] }) }
                    .exceptionOrNull()?.let { failure.addSuppressed(it) }
            }
            throw failure
        }
    }

    /** 布局按本地账号 ID 保存。只替换本次导入账号的布局，保留其他本机账号的配置。 */
    private fun remapLibraryLayouts(
        settings: Map<String, Any?>,
        previous: Map<String, *>,
        localIds: Map<String, String>,
    ): Map<String, Any?> {
        val key = "${clientPlatform.flavorTag}_server_library_layouts"
        val raw = settings[key] as? String ?: return settings
        if (localIds.isEmpty()) return settings - key
        fun layouts(value: String): JsonObject? =
            if (value.isBlank()) JsonObject(emptyMap())
            else runCatching { json.parseToJsonElement(value) as? JsonObject }.getOrNull()

        val imported = layouts(raw) ?: return settings - key
        val merged = layouts(previous[key] as? String ?: "").orEmpty().toMutableMap()
        for ((backupId, localId) in localIds) {
            val layout = imported[backupId]
            if (layout == null) merged.remove(localId) else merged[localId] = layout
        }
        return settings + (key to if (merged.isEmpty()) "" else JsonObject(merged).toString())
    }

    private fun commitPrefs(prefs: SharedPreferences, values: Map<String, Any?>) {
        prefs.commitChecked("备份设置保存失败") {
            values.forEach { (k, v) ->
                when (v) {
                    null -> remove(k)
                    is Set<*> -> putStringSet(k, v.filterIsInstance<String>().toSet())
                    is Boolean -> putBoolean(k, v)
                    is Int -> putInt(k, v)
                    is Long -> putLong(k, v)
                    is Float -> putFloat(k, v)
                    is String -> putString(k, v)
                }
            }
        }
    }

    private fun toSettingValue(v: Any?): BackupSettingValue = when (v) {
        null -> BackupSettingValue(BackupSettingType.NULL)
        is Boolean -> BackupSettingValue(BackupSettingType.BOOLEAN, JsonPrimitive(v))
        is Int -> BackupSettingValue(BackupSettingType.INT, JsonPrimitive(v))
        is Long -> BackupSettingValue(BackupSettingType.LONG, JsonPrimitive(v))
        is Float -> BackupSettingValue(BackupSettingType.FLOAT, JsonPrimitive(v))
        is Double -> BackupSettingValue(BackupSettingType.DOUBLE, JsonPrimitive(v))
        else -> BackupSettingValue(BackupSettingType.STRING, JsonPrimitive(v.toString()))
    }

    private fun fromSettingValue(sv: BackupSettingValue): Any? {
        val prim = sv.value ?: return null
        if (prim.isString != (sv.type == BackupSettingType.STRING)) return null
        return when (sv.type) {
            BackupSettingType.NULL -> null
            BackupSettingType.BOOLEAN -> prim.booleanOrNull
            BackupSettingType.INT -> prim.intOrNull
            BackupSettingType.LONG -> prim.longOrNull
            BackupSettingType.FLOAT -> prim.floatOrNull
            BackupSettingType.DOUBLE -> prim.content.toDoubleOrNull()
            BackupSettingType.STRING -> prim.content
        }
    }

    private fun utcNowIso(): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())
}
