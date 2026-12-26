package app.cineark.tv.core.settings

/** 解析 TMDB API Key：优先用户设置项，回退到构建期注入的 BuildConfig.TMDB_API_KEY。 */
internal fun resolveTmdbKey(userKey: String, buildKey: String): String =
    userKey.trim().ifBlank { buildKey.trim() }

/** 将应用语言设置映射为 TMDB API 语言代码。 */
internal fun resolveTmdbLanguage(prefLang: String): String = when (prefLang.lowercase()) {
    "en" -> "en-US"
    "ja" -> "ja-JP"
    else -> "zh-CN"
}
