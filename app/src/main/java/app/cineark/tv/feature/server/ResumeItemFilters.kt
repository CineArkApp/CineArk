package app.cineark.tv.feature.server

/** 历史页严格过滤：仅保留未播完的续播条目，彻底排除已播完（userDataPlayed == true 或进度 >= 100%）。 */
internal fun isUnfinishedResumeItem(item: LibraryItem): Boolean {
    if (item.id.isBlank()) return false
    if (item.userDataPlayed) return false
    val run = item.runTicks
    val pos = item.playbackPositionTicks
    if (run != null && run > 0L && pos != null && pos >= run) return false
    return true
}

/** 对单服续播列表执行未完成过滤、去重，并按最近播放时间降序排列。 */
internal fun filterAndSortResumeItems(items: List<LibraryItem>): List<LibraryItem> =
    items
        .asSequence()
        .filter(::isUnfinishedResumeItem)
        .distinctBy { it.id }
        .sortedByDescending { it.lastPlayedMs ?: Long.MIN_VALUE }
        .toList()
