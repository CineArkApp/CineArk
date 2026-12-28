package app.cineark.tv.core.auth

import android.content.Context
import androidx.core.content.edit

/**
 * 独立持久化最近一次激活的账户 ID，避免与「谁在看」置顶排序（last_used）混用。
 */
class ActiveAccountStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getActiveAccountId(): String? =
        prefs.getString(KEY_ACTIVE_ACCOUNT_ID, null)?.trim()?.takeIf { it.isNotEmpty() }

    fun setActiveAccountId(serverId: String?) {
        val clean = serverId?.trim()?.takeIf { it.isNotEmpty() }
        if (clean == null) {
            prefs.edit { remove(KEY_ACTIVE_ACCOUNT_ID) }
        } else {
            prefs.edit { putString(KEY_ACTIVE_ACCOUNT_ID, clean) }
        }
    }

    fun clearIfMatches(serverId: String) {
        if (getActiveAccountId() == serverId) {
            prefs.edit { remove(KEY_ACTIVE_ACCOUNT_ID) }
        }
    }

    companion object {
        private const val PREFS_NAME = "cineark_active_account"
        private const val KEY_ACTIVE_ACCOUNT_ID = "active_account_id"

        /** 启动时优先恢复上次选中账号；若该账号已删除则回退到列表首位。 */
        fun <T> resolveStartupServer(servers: List<T>, savedActiveId: String?, idOf: (T) -> String): T? =
            savedActiveId?.takeIf { it.isNotBlank() }?.let { id ->
                servers.firstOrNull { idOf(it) == id }
            } ?: servers.firstOrNull()
    }
}
