package app.cineark.tv.core.settings

import app.cineark.tv.core.clientPlatform

/** 解析 TMDB API Key：优先用户设置项，回退到构建期注入的 clientPlatform.tmdbApiKey。 */
fun resolveTmdbKey(userKey: String, buildKey: String): String =
    userKey.trim().ifBlank { buildKey.trim() }

/** 将应用语言设置映射为 TMDB API 语言代码。 */
fun resolveTmdbLanguage(prefLang: String): String = when (prefLang.lowercase()) {
    "en" -> "en-US"
    "ja" -> "ja-JP"
    else -> "zh-CN"
}
