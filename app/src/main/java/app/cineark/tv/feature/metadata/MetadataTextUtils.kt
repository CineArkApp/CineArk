package app.cineark.tv.feature.metadata

/** 过滤 Wikipedia 消歧义页面（例如「西都可以指：…」）。 */
internal fun isWikipediaDisambiguation(pageType: String?, extract: String): Boolean {
    if (pageType.equals("disambiguation", ignoreCase = true)) return true
    val lower = extract.lowercase()
    return "可以指：" in extract || "可以指:" in extract || "may refer to:" in lower
}
