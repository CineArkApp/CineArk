package app.cineark.tv.core.auth

import android.content.Context
import androidx.core.content.edit
import app.cineark.tv.core.clientPlatform
import java.util.UUID

/**
 * 每安装实例唯一且持久化的 Emby / Jellyfin DeviceId 存储。
 *
 * 刻意独立于 `cineark_settings`（不参与账号备份导出），避免在一台设备导出备份并恢复到另一台设备后
 * 出现多设备共享同一个 DeviceId 导致的会话互踢或 401/403 风控封禁。
 */
object DeviceIdentityStore {
    private const val PREF_NAME = "cineark_device_identity"
    private const val KEY_DEVICE_ID = "device_id"

    @Volatile
    private var cachedDeviceId: String? = null

    fun getDeviceId(context: Context): String {
        cachedDeviceId?.let { return it }
        return synchronized(this) {
            cachedDeviceId?.let { return@synchronized it }
            val appCtx = runCatching { context.applicationContext }.getOrNull() ?: context
            val prefs = runCatching { appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE) }.getOrNull()
            if (prefs == null) {
                return@synchronized clientPlatform.embyDeviceId
            }
            val existing = prefs.getString(KEY_DEVICE_ID, null)?.trim().orEmpty()
            val resolved = if (existing.isNotEmpty() && existing != clientPlatform.embyDeviceId) {
                existing
            } else {
                generateNewDeviceId().also { created ->
                    prefs.edit { putString(KEY_DEVICE_ID, created) }
                }
            }
            cachedDeviceId = resolved
            resolved
        }
    }

    internal fun generateNewDeviceId(uuid: String = UUID.randomUUID().toString()): String =
        "cineark-${clientPlatform.flavorTag}-$uuid"

    internal fun clearCacheForTest() {
        synchronized(this) {
            cachedDeviceId = null
        }
    }
}
