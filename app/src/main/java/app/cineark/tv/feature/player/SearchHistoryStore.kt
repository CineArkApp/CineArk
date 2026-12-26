package app.cineark.tv.feature.player

import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal const val MAX_SEARCH_HISTORY_ENTRIES = 16

internal interface SearchHistoryStorage {
    fun load(): List<String>
    fun save(entries: List<String>)
}

internal object NoOpSearchHistoryStorage : SearchHistoryStorage {
    override fun load(): List<String> = emptyList()
    override fun save(entries: List<String>) = Unit
}

/**
 * 全局共享的搜索历史存储：基于独立 SharedPreferences 持久化最近确认搜索的关键词。
 */
internal class SearchHistoryStore(appContext: Context) : SearchHistoryStorage {
    private val prefs by lazy {
        appContext.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    override fun load(): List<String> =
        decodeSearchHistory(prefs.getString(KEY_ENTRIES, null))

    override fun save(entries: List<String>) {
        prefs.edit().putString(KEY_ENTRIES, encodeSearchHistory(entries)).apply()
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
