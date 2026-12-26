package app.cineark.tv.core.auth

import android.content.Context
import app.cineark.tv.feature.server.MediaServer

/**
 * 独立持久化最近一次激活的账户 ID，避免与「谁在看」置顶排序（last_used）混用。
 */
internal class ActiveAccountStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getActiveAccountId(): String? =
        prefs.getString(KEY_ACTIVE_ACCOUNT_ID, null)?.trim()?.takeIf { it.isNotEmpty() }

    fun setActiveAccountId(serverId: String?) {
        val clean = serverId?.trim()?.takeIf { it.isNotEmpty() }
        if (clean == null) {
            prefs.edit().remove(KEY_ACTIVE_ACCOUNT_ID).apply()
        } else {
            prefs.edit().putString(KEY_ACTIVE_ACCOUNT_ID, clean).apply()
        }
    }

    fun clearIfMatches(serverId: String) {
        if (getActiveAccountId() == serverId) {
            prefs.edit().remove(KEY_ACTIVE_ACCOUNT_ID).apply()
        }
    }

    companion object {
        private const val PREFS_NAME = "cineark_active_account"
        private const val KEY_ACTIVE_ACCOUNT_ID = "active_account_id"

        /** 启动时优先恢复上次选中账号；若该账号已删除则回退到列表首位。 */
        fun resolveStartupServer(servers: List<MediaServer>, savedActiveId: String?): MediaServer? =
            savedActiveId?.takeIf { it.isNotBlank() }?.let { id ->
                servers.firstOrNull { it.id == id }
            } ?: servers.firstOrNull()
    }
}
