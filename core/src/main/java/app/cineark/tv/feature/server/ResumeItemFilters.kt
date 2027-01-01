package app.cineark.tv.feature.server

/** 仅保留未播完条目（用于 Next Up 与通用未完播判定，允许尚未开始播放的 0 进度单集）。 */
internal fun isUnfinishedResumeItem(item: LibraryItem): Boolean {
    if (item.id.isBlank()) return false
    if (item.userDataPlayed) return false
    val run = item.runTicks
    val pos = item.playbackPositionTicks
    if (run != null && run > 0L && pos != null && pos >= run) return false
    return true
}

/**
 * 真实续播条目判定：必须未播完且存在真实播放进度（`playbackPositionTicks > 0`）。
 * Emby 4.8+ 的 `/Users/{uid}/Items/Resume` 可能混入 0 进度的 Next Up 下一集，此处统一过滤避免串入「继续观看 / 观看记录」。
 */
internal fun hasActiveResumeProgress(item: LibraryItem): Boolean =
    isUnfinishedResumeItem(item) && (item.playbackPositionTicks ?: 0L) > 0L

/**
 * 比较两集在同一剧集中的正片先后顺序：返回 `candidate` 是否严格早于 `reference`。
 * 特别篇（Season 0）不参与正片顺序清理或折叠，避免误伤特别篇续播进度。
 */
fun isEarlierEpisodeInSeries(candidate: LibraryItem, reference: LibraryItem): Boolean {
    if (candidate.type != ItemType.EPISODE || reference.type != ItemType.EPISODE) return false
    if (candidate.id.isBlank() || candidate.id == reference.id) return false
    val cSeries = candidate.seriesId?.takeIf { it.isNotBlank() } ?: return false
    val rSeries = reference.seriesId?.takeIf { it.isNotBlank() } ?: return false
    if (cSeries != rSeries) return false
    val cSeason = candidate.parentIndexNumber
    val rSeason = reference.parentIndexNumber
    if (cSeason == 0 || rSeason == 0) return false
    if (cSeason != null && rSeason != null && cSeason != rSeason) {
        return cSeason < rSeason
    }
    val sameSeason = when {
        cSeason != null && rSeason != null -> true
        !candidate.seasonId.isNullOrBlank() && !reference.seasonId.isNullOrBlank() ->
            candidate.seasonId == reference.seasonId
        !candidate.seasonName.isNullOrBlank() && !reference.seasonName.isNullOrBlank() ->
            candidate.seasonName.equals(reference.seasonName, ignoreCase = true)
        else -> true
    }
    if (!sameSeason) return false
    val cEp = candidate.indexNumber
    val rEp = reference.indexNumber
    return cEp != null && rEp != null && cEp < rEp
}

/** 找出同一剧集中早于 `completedEpisode`、且仍残留未播完续播进度的旧单集。 */
fun findStaleEarlierEpisodeResumes(
    completedEpisode: LibraryItem,
    candidates: Iterable<LibraryItem>,
): List<LibraryItem> =
    candidates
        .asSequence()
        .filter { candidate ->
            isUnfinishedResumeItem(candidate) &&
                (candidate.playbackPositionTicks ?: 0L) > 0L &&
                isEarlierEpisodeInSeries(candidate, completedEpisode)
        }
        .distinctBy { it.id }
        .toList()

/**
 * 对单服续播列表执行未完成过滤、排序与去重：
 * 1. 按最近播放时间降序排列（同时间点时优先较后季/集）；
 * 2. 同一剧集的普通正片单集仅保留优先级最高的一条，避免旧集残留进度与新集同时占屏。
 */
fun filterAndSortResumeItems(items: List<LibraryItem>): List<LibraryItem> =
    items
        .asSequence()
        .filter(::hasActiveResumeProgress)
        .distinctBy { it.id }
        .sortedWith(
            compareByDescending<LibraryItem> { it.lastPlayedMs ?: Long.MIN_VALUE }
                .thenByDescending {
                    if (it.type == ItemType.EPISODE && it.parentIndexNumber != 0) {
                        it.parentIndexNumber ?: Int.MIN_VALUE
                    } else {
                        Int.MIN_VALUE
                    }
                }
                .thenByDescending {
                    if (it.type == ItemType.EPISODE && it.parentIndexNumber != 0) {
                        it.indexNumber ?: Int.MIN_VALUE
                    } else {
                        Int.MIN_VALUE
                    }
                },
        )
        .distinctBy {
            if (it.type == ItemType.EPISODE && !it.seriesId.isNullOrBlank() && it.parentIndexNumber != 0) {
                "series:${it.seriesId}"
            } else {
                "item:${it.id}"
            }
        }
        .toList()

/** 单集卡片映射到所属整部剧集占位条目，供长按菜单一键「整部剧标为已看」使用。 */
fun resolveSeriesPlayedTarget(item: LibraryItem): LibraryItem? {
    if (item.type != ItemType.EPISODE) return null
    val seriesId = item.seriesId?.takeIf { it.isNotBlank() } ?: return null
    return LibraryItem(
        id = seriesId,
        name = item.seriesName?.takeIf { it.isNotBlank() } ?: item.name,
        type = ItemType.SERIES,
        userDataPlayed = false,
    )
}

/**
 * 过滤并去重「接下来观看 (Next Up)」剧集：
 * 仅保留未播完的单集，排除已在「继续观看」中出现的同 ID 条目，
 * 并排除同一剧集中早于「继续观看」当前在看集数的旧集（避免新集在续播、旧集在接下来观看同时出现）。
 */
fun filterNextUpItems(
    nextUp: List<LibraryItem>,
    resumeItems: List<LibraryItem> = emptyList(),
): List<LibraryItem> {
    if (nextUp.isEmpty()) return emptyList()
    val resumeIds = resumeItems.mapTo(HashSet(resumeItems.size)) { it.id }
    return nextUp
        .asSequence()
        .filter { candidate ->
            candidate.type == ItemType.EPISODE &&
                isUnfinishedResumeItem(candidate) &&
                candidate.id !in resumeIds &&
                resumeItems.none { active -> isEarlierEpisodeInSeries(candidate, active) }
        }
        .distinctBy { it.id }
        .toList()
}
