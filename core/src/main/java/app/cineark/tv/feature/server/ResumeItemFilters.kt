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
fun filterAndSortResumeItems(items: List<LibraryItem>): List<LibraryItem> =
    items
        .asSequence()
        .filter(::isUnfinishedResumeItem)
        .distinctBy { it.id }
        .sortedByDescending { it.lastPlayedMs ?: Long.MIN_VALUE }
        .toList()

/** 过滤并去重「接下来观看 (Next Up)」剧集：仅保留未播完的单集，并排除已在「继续观看」中出现的同 ID 条目。 */
fun filterNextUpItems(
    nextUp: List<LibraryItem>,
    resumeItems: List<LibraryItem> = emptyList(),
): List<LibraryItem> {
    if (nextUp.isEmpty()) return emptyList()
    val resumeIds = resumeItems.mapTo(HashSet(resumeItems.size)) { it.id }
    return nextUp
        .asSequence()
        .filter { it.type == ItemType.EPISODE && isUnfinishedResumeItem(it) && it.id !in resumeIds }
        .distinctBy { it.id }
        .toList()
}
