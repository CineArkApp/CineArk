package app.cineark.tv.feature.details

import app.cineark.tv.feature.server.LibraryItem

/** 选集分段区间（≤15 集单段；16–100 集每 20 集一段；>100 集每 50 集一段）。 */
data class EpisodeRangeBucket(
    val startIndex: Int,
    val endIndexExclusive: Int,
    val label: String,
)

/**
 * 按正序 / 倒序排列选集展示列表：
 * 倒序时若单集未携带服务端 `indexNumber`，先补齐其在正序列表中的 1-based 集号，
 * 确保反转后分段胶囊（如 `60-41`）与数字网格编号始终对应真实集号。
 */
fun orderEpisodesForDisplay(
    episodes: List<LibraryItem>,
    descending: Boolean,
): List<LibraryItem> {
    if (!descending || episodes.size <= 1) return episodes
    return episodes.mapIndexed { idx, item ->
        if (item.indexNumber != null) item else item.copy(indexNumber = idx + 1)
    }.asReversed()
}

fun buildEpisodeRangeBuckets(episodes: List<LibraryItem>): List<EpisodeRangeBucket> {
    val total = episodes.size
    if (total == 0) return emptyList()
    val bucketSize = when {
        total <= 15 -> total
        total <= 100 -> 20
        else -> 50
    }
    val result = mutableListOf<EpisodeRangeBucket>()
    var start = 0
    while (start < total) {
        val end = (start + bucketSize).coerceAtMost(total)
        val firstNum = episodes[start].indexNumber ?: (start + 1)
        val lastNum = episodes[end - 1].indexNumber ?: end
        val label = if (firstNum == lastNum) "$firstNum" else "$firstNum-$lastNum"
        result += EpisodeRangeBucket(start, end, label)
        start = end
    }
    return result
}

fun findEpisodeBucketIndex(
    buckets: List<EpisodeRangeBucket>,
    episodes: List<LibraryItem>,
    currentItemId: String?,
): Int {
    if (buckets.isEmpty()) return 0
    val epIdx = currentItemId?.let { id -> episodes.indexOfFirst { it.id == id } } ?: -1
    if (epIdx < 0) return 0
    return buckets.indexOfFirst { epIdx in it.startIndex until it.endIndexExclusive }.coerceAtLeast(0)
}
