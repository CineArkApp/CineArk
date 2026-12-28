package app.cineark.tv.feature.search

import android.content.Context
import androidx.core.content.edit
import app.cineark.tv.core.data.commitChecked
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal const val MAX_SEARCH_HISTORY_ENTRIES = 16

internal interface SearchHistoryStorage {
    fun load(accountId: String?): List<String>
    fun save(accountId: String?, entries: List<String>)
}

internal object NoOpSearchHistoryStorage : SearchHistoryStorage {
    override fun load(accountId: String?): List<String> = emptyList()
    override fun save(accountId: String?, entries: List<String>) = Unit
}

/**
 * 共享模式沿用旧键，独立模式使用本地账户 ID，禁止从共享记录回填。
 */
internal class SearchHistoryStore(appContext: Context) : SearchHistoryStorage {
    private val prefs by lazy {
        appContext.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private fun key(accountId: String?) = if (accountId == null) KEY_ENTRIES else "entries.account.$accountId"

    override fun load(accountId: String?): List<String> =
        decodeSearchHistory(prefs.getString(key(accountId), null))

    override fun save(accountId: String?, entries: List<String>) {
        prefs.edit {
            if (entries.isEmpty()) remove(key(accountId))
            else putString(key(accountId), encodeSearchHistory(entries))
        }
    }

    /** 只有磁盘删除完成后，账户清理队列才能确认该项。 */
    suspend fun removeAccount(accountId: String) = withContext(Dispatchers.IO) {
        prefs.commitChecked("无法清理账户搜索记录") { remove(key(accountId)) }
    }

    companion object {
        private const val PREFS_NAME = "cineark_search_history"
        private const val KEY_ENTRIES = "entries"
        private val json = Json { ignoreUnknownKeys = true }

        internal fun normalizeSearchHistory(
            entries: List<String>,
            maxEntries: Int = MAX_SEARCH_HISTORY_ENTRIES,
        ): List<String> {
            if (maxEntries <= 0 || entries.isEmpty()) return emptyList()
            val seen = HashSet<String>(entries.size)
            val result = ArrayList<String>(entries.size.coerceAtMost(maxEntries))
            for (raw in entries) {
                val trimmed = raw.trim()
                if (trimmed.isEmpty()) continue
                val key = trimmed.lowercase()
                if (seen.add(key)) {
                    result += trimmed
                    if (result.size >= maxEntries) break
                }
            }
            return result
        }

        internal fun decodeSearchHistory(
            raw: String?,
            maxEntries: Int = MAX_SEARCH_HISTORY_ENTRIES,
        ): List<String> {
            if (raw.isNullOrBlank()) return emptyList()
            val decoded = runCatching { json.decodeFromString<List<String>>(raw) }.getOrNull()
                ?: return emptyList()
            return normalizeSearchHistory(decoded, maxEntries)
        }

        internal fun encodeSearchHistory(
            entries: List<String>,
            maxEntries: Int = MAX_SEARCH_HISTORY_ENTRIES,
        ): String = json.encodeToString(normalizeSearchHistory(entries, maxEntries))

        internal fun recordSearchHistoryEntry(
            current: List<String>,
            query: String,
            maxEntries: Int = MAX_SEARCH_HISTORY_ENTRIES,
        ): List<String> {
            val normalized = query.trim()
            if (normalized.isEmpty()) return normalizeSearchHistory(current, maxEntries)
            return normalizeSearchHistory(listOf(normalized) + current, maxEntries)
        }

        internal fun removeSearchHistoryEntry(
            current: List<String>,
            query: String,
        ): List<String> {
            val normalized = query.trim()
            if (normalized.isEmpty()) return current
            return current.filterNot { it.trim().equals(normalized, ignoreCase = true) }
        }
    }
}
