package app.cineark.tv.feature.server

import app.cineark.tv.core.data.home.ChartMediaType
import app.cineark.tv.core.model.formatDynamicRangeLabel
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.feature.metadata.CastMember
/** 合并单条完整详情时保留缺失静态字段，但始终以 fresh 权威 UserData（已看/续播进度）为准。 */
fun mergeLibraryItemPreservingExisting(base: LibraryItem, fresh: LibraryItem): LibraryItem =
    fresh.copy(
        year = fresh.year ?: base.year,
        overview = fresh.overview?.takeIf { it.isNotBlank() } ?: base.overview,
        runTicks = fresh.runTicks ?: base.runTicks,
        imageTag = fresh.imageTag ?: base.imageTag,
        parentIndexNumber = fresh.parentIndexNumber ?: base.parentIndexNumber,
        indexNumber = fresh.indexNumber ?: base.indexNumber,
        unplayedItemCount = fresh.unplayedItemCount ?: base.unplayedItemCount,
        seriesName = fresh.seriesName?.takeIf { it.isNotBlank() } ?: base.seriesName,
        status = fresh.status?.takeIf { it.isNotBlank() } ?: base.status,
        endYear = fresh.endYear ?: base.endYear,
        officialRating = fresh.officialRating?.takeIf { it.isNotBlank() } ?: base.officialRating,
        resolution = fresh.resolution ?: base.resolution,
        videoRange = fresh.videoRange ?: base.videoRange,
        dvProfile = fresh.dvProfile ?: base.dvProfile,
        audioSummary = fresh.audioSummary ?: base.audioSummary,
        studios = fresh.studios.ifEmpty { base.studios },
        people = fresh.people.ifEmpty { base.people },
        castMembers = fresh.castMembers.ifEmpty { base.castMembers },
        mediaVersions = fresh.mediaVersions.ifEmpty { base.mediaVersions },
        backdropUrl = fresh.backdropUrl ?: base.backdropUrl,
        logoUrl = fresh.logoUrl ?: base.logoUrl,
        genres = fresh.genres.ifEmpty { base.genres },
        communityRating = fresh.communityRating ?: base.communityRating,
        criticRating = fresh.criticRating ?: base.criticRating,
        imdbId = fresh.imdbId ?: base.imdbId,
        tmdbId = fresh.tmdbId ?: base.tmdbId,
        tvdbId = fresh.tvdbId ?: base.tvdbId,
        remoteTrailerUrl = fresh.remoteTrailerUrl ?: base.remoteTrailerUrl,
        seriesId = fresh.seriesId ?: base.seriesId,
        seasonId = fresh.seasonId ?: base.seasonId,
        chapters = fresh.chapters.ifEmpty { base.chapters },
        doubanId = fresh.doubanId ?: base.doubanId,
        trickplay = fresh.trickplay.ifEmpty { base.trickplay },
        originalTitle = fresh.originalTitle?.takeIf { it.isNotBlank() } ?: base.originalTitle,
        seasonName = fresh.seasonName?.takeIf { it.isNotBlank() } ?: base.seasonName,
    )

/** 统一续播位置解析：优先服务器未完播进度；服务器已标已看时不复活本地旧进度。 */
fun resolveResumePositionMs(
    overrideResumeMs: Long?,
    serverPlayed: Boolean,
    serverResumeMs: Long,
    localPosition: app.cineark.tv.core.player.db.PlaybackPosition?,
    durationMs: Long,
    serverLastPlayedMs: Long? = null,
): Long {
    if (overrideResumeMs != null) return overrideResumeMs.coerceAtLeast(0L)
    if (localPosition != null && localPosition.hasPriorityOver(serverLastPlayedMs)) {
        if (localPosition.playedChangePending || localPosition.watched) return 0L
        return localPosition.positionMs.coerceAtLeast(0L).let { if (durationMs > 0 && it >= durationMs) 0L else it }
    }
    val validServerResume = if (serverResumeMs > 0L && (durationMs <= 0L || serverResumeMs < durationMs * 0.90)) {
        serverResumeMs
    } else 0L
    if (validServerResume > 0L) return validServerResume
    if (serverPlayed) return 0L
    val local = localPosition ?: return 0L
    if (local.watched || local.positionMs <= 0L) return 0L
    val effectiveDur = if (durationMs > 0L) durationMs else local.durationMs
    return if (effectiveDur <= 0L || local.positionMs < effectiveDur * 0.90) local.positionMs else 0L
}

/** 相似推荐目标 ID：单集/季统一映射为所属剧集 seriesId，避免向服务端传入 Episode ID 返回空数组。 */
fun resolveSimilarTargetId(item: LibraryItem): String =
    if ((item.type == ItemType.EPISODE || item.type == ItemType.SEASON) && !item.seriesId.isNullOrBlank()) {
        item.seriesId
    } else {
        item.id
    }

/** 兜底相似推荐查询类型：电影推电影，剧集/单集/季推剧集，其余推电影与剧集。 */
fun resolveSimilarFallbackTypes(type: ItemType?): List<ItemType> = when (type) {
    ItemType.MOVIE -> listOf(ItemType.MOVIE)
    ItemType.SERIES, ItemType.EPISODE, ItemType.SEASON -> listOf(ItemType.SERIES)
    else -> listOf(ItemType.MOVIE, ItemType.SERIES)
}

/** 仅当异步操作的目标条目仍属于当前详情页时才弹提示，避免切页后晚回包误弹。 */
fun shouldEmitDetailsNoticeForItem(
    targetItem: LibraryItem,
    currentItem: LibraryItem?,
): Boolean {
    val cur = currentItem ?: return false
    if (cur.id == targetItem.id) return true
    if (!targetItem.seriesId.isNullOrBlank() && cur.id == targetItem.seriesId) return true
    if (!targetItem.seriesId.isNullOrBlank() && cur.seriesId == targetItem.seriesId) return true
    return false
}

/** 将 Emby/Jellyfin 媒体库视图 collectionType 映射为 browsePage 类型筛选；空列表表示直接列举目录子项。 */
fun resolveLibraryViewTypes(collectionType: String?): List<ItemType> =
    when (collectionType?.trim()?.lowercase()) {
        "movies" -> listOf(ItemType.MOVIE)
        "tvshows" -> listOf(ItemType.SERIES)
        "music" -> listOf(ItemType.MUSIC)
        "boxsets", "playlists", "homevideos", "books", "photos" -> emptyList()
        else -> listOf(ItemType.MOVIE, ItemType.SERIES)
    }

/** 根据「首页推荐过滤」中勾选的屏蔽媒体库，收集所属条目的 ID 集合。 */
fun computeExcludedViewItemIds(
    sections: List<app.cineark.tv.feature.server.HomeLibrarySection>,
    filter: String,
): Set<String> {
    val tokens = filter.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() && it != "未设置" }
    if (tokens.isEmpty() || sections.isEmpty()) return emptySet()
    val excludedSet = tokens.map { it.lowercase() }.toSet()
    return sections
        .filter { sec ->
            sec.view.name.trim().lowercase() in excludedSet ||
                sec.view.id.trim().lowercase() in excludedSet
        }
        .flatMap { it.items }
        .map { it.id }
        .toSet()
}

/** 按「首页推荐过滤」规则筛选 Hero 候选池：支持多选类型（电影/剧集）、屏蔽媒体库条目与屏蔽关键词（分级/类型）。 */
fun filterHeroCandidates(
    pool: List<LibraryItem>,
    filter: String,
    excludedItemIds: Set<String> = emptySet(),
): List<LibraryItem> {
    if (pool.isEmpty()) return emptyList()
    val f = filter.trim()
    if (f.isEmpty() || f == "未设置") return pool
    val tokens = f.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return pool
    val wantMovies = tokens.any { it == "仅电影" || it == "电影" }
    val wantSeries = tokens.any { it == "仅剧集" || it == "剧集" }
    val excludeTokens = tokens
        .filterNot { it == "仅电影" || it == "电影" || it == "仅剧集" || it == "剧集" || it == "未设置" }
        .map { it.lowercase() }
    return pool.filter { item ->
        if (item.id in excludedItemIds) return@filter false
        val typeOk = when {
            wantMovies && !wantSeries -> item.type == ItemType.MOVIE
            wantSeries && !wantMovies -> item.type == ItemType.SERIES || item.type == ItemType.EPISODE
            else -> true
        }
        if (!typeOk) return@filter false
        if (excludeTokens.isEmpty()) return@filter true
        val rating = item.officialRating?.trim()?.lowercase().orEmpty()
        val genres = item.genres.map { it.trim().lowercase() }
        excludeTokens.none { tok ->
            (rating.isNotEmpty() && rating == tok) || genres.any { g -> g == tok || tok in g }
        }
    }
}

/** 将首页公共榜单条目匹配到服务器可播库条目（优先 TMDB ID 精确匹配，其次标题+类型+年份）。 */
fun matchServerItemForChartWork(
    work: ChartWork,
    candidates: List<LibraryItem>,
): LibraryItem? {
    if (candidates.isEmpty()) return null
    val expectedType = if (work.mediaType == ChartMediaType.MOVIE) ItemType.MOVIE else ItemType.SERIES
    val tmdbStr = work.tmdbId?.toString()
    if (!tmdbStr.isNullOrBlank()) {
        val byId = candidates.firstOrNull { it.tmdbId == tmdbStr && it.type == expectedType }
            ?: candidates.firstOrNull { it.tmdbId == tmdbStr }
        if (byId != null) return byId
    }
    val targetTitle = normalizeTitle(work.title)
    if (targetTitle.isBlank()) return null
    val typed = candidates.filter { it.type == expectedType }
    val pool = typed.ifEmpty { candidates.filter { it.type == ItemType.MOVIE || it.type == ItemType.SERIES } }
    return pool.firstOrNull { item ->
        val titleMatch = normalizeTitle(item.name) == targetTitle ||
            normalizeTitle(item.seriesName.orEmpty()) == targetTitle
        val yearMatch = work.year == null || item.year == null || kotlin.math.abs(work.year - item.year) <= 1
        titleMatch && yearMatch
    }
}

private fun normalizeTitle(raw: String): String =
    raw.trim().lowercase().replace(Regex("[\\s·:：\\-—_!！?？,，.。'\"()（）]"), "")

/** 合并 TMDB 演职员与服务器演职员（保留 serverPersonId 及头像兜底）。 */
fun mergeCastMembers(
    tmdbCast: List<CastMember>,
    serverCast: List<CastMember>,
): List<CastMember> {
    if (tmdbCast.isEmpty()) return serverCast
    if (serverCast.isEmpty()) return tmdbCast
    val byName = serverCast.associateBy { normalizeTitle(it.name) }
    return tmdbCast.map { tm ->
        val srv = byName[normalizeTitle(tm.name)]
        if (srv != null) {
            tm.copy(
                serverPersonId = tm.serverPersonId ?: srv.serverPersonId,
                profileUrl = tm.profileUrl ?: srv.profileUrl,
                character = tm.character ?: srv.character,
            )
        } else tm
    }
}

/** 组装 Emby/Jellyfin AnyProviderIdEquals 查询参数（tmdb.X / imdb.ttX / tvdb.X）。 */
fun buildProviderIdQueries(
    tmdbId: String? = null,
    imdbId: String? = null,
    tvdbId: String? = null,
): List<String> = buildList {
    tmdbId?.trim()?.takeIf { it.isNotEmpty() }?.let { add("tmdb.$it") }
    imdbId?.trim()?.takeIf { it.isNotEmpty() }?.let { add("imdb.$it") }
    tvdbId?.trim()?.takeIf { it.isNotEmpty() }?.let { add("tvdb.$it") }
}

/** 跨服务器条目匹配：优先 TMDB/IMDb ID 精确匹配，其次标题/原名+年份匹配。 */
fun matchCrossServerItem(
    title: String,
    originalTitle: String? = null,
    year: Int? = null,
    tmdbId: String? = null,
    imdbId: String? = null,
    expectedType: ItemType? = null,
    candidates: List<LibraryItem>,
): LibraryItem? {
    if (candidates.isEmpty()) return null
    val typed = if (expectedType != null) candidates.filter { it.type == expectedType } else candidates
    val pool = typed.ifEmpty { candidates }
    if (!tmdbId.isNullOrBlank()) {
        pool.firstOrNull { it.tmdbId == tmdbId }?.let { return it }
    }
    if (!imdbId.isNullOrBlank()) {
        pool.firstOrNull { it.imdbId.equals(imdbId, ignoreCase = true) }?.let { return it }
    }
    val targets = listOfNotNull(
        normalizeTitle(title).takeIf { it.isNotEmpty() },
        originalTitle?.let { normalizeTitle(it) }?.takeIf { it.isNotEmpty() },
    )
    if (targets.isEmpty()) return null
    return pool.firstOrNull { item ->
        val itemNames = listOfNotNull(
            normalizeTitle(item.name).takeIf { it.isNotEmpty() },
            item.seriesName?.let { normalizeTitle(it) }?.takeIf { it.isNotEmpty() },
        )
        val nameMatch = targets.any { t -> t in itemNames }
        val yearMatch = year == null || item.year == null || kotlin.math.abs(year - item.year) <= 1
        nameMatch && yearMatch
    }
}

fun buildCrossServerCandidates(
    server: MediaServer,
    item: LibraryItem,
    labelPrefix: String = "",
): List<CrossServerVersionCandidate> {
    val serverTitle = server.name.ifBlank { server.baseUrl }
    val userPart = server.username?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
    val label = "$labelPrefix$serverTitle$userPart"
    if (item.mediaVersions.isEmpty()) {
        val res = item.resolution ?: "默认流"
        val rangeLabel = formatDynamicRangeLabel(item.videoRange, item.dvProfile)
        val detail = listOfNotNull(rangeLabel, item.audioSummary).joinToString(" · ")
        return listOf(
            CrossServerVersionCandidate(
                key = "${server.id}:${item.id}:default",
                server = server,
                item = item,
                version = null,
                serverLabel = label,
                displayName = item.name,
                resolutionSpec = res,
                detailSpec = detail.ifBlank { "默认播放流" },
            ),
        )
    }
    val titleHints = listOfNotNull(item.seriesName, item.name, item.originalTitle)
    return item.mediaVersions.mapIndexed { idx, ver ->
        val cleanName = stripVersionTitlePrefix(ver.name, titleHints, item.year)
            .ifBlank { ver.name.ifBlank { item.name } }
        val mbps = ver.bitrate?.let {
            if (it >= 1_000_000L) "%.1f Mbps".format(it / 1_000_000.0) else "${it / 1000L} kbps"
        }
        val sizeStr = ver.sizeBytes?.let { bytes ->
            val gb = bytes / (1024.0 * 1024.0 * 1024.0)
            if (gb >= 1.0) "%.1f GB".format(gb) else "${bytes / (1024 * 1024)} MB"
        }
        val rangeLabel = formatDynamicRangeLabel(ver.videoRange, ver.dvProfile)
        val resHead = listOfNotNull(ver.resolution, rangeLabel, mbps).joinToString(" · ")
            .ifBlank { cleanName }
        val containerLabel = ver.container?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("strm", ignoreCase = true) }
            ?.uppercase()
        val detail = listOfNotNull(ver.videoCodec, ver.audioSummary, containerLabel, sizeStr).joinToString(" / ")
        CrossServerVersionCandidate(
            key = "${server.id}:${item.id}:${ver.id}:$idx",
            server = server,
            item = item,
            version = ver,
            serverLabel = label,
            displayName = cleanName,
            resolutionSpec = resHead,
            detailSpec = detail.ifBlank {
                cleanName.takeIf { !it.equals(resHead, ignoreCase = true) } ?: "未探测媒体信息"
            },
        )
    }
}

/** 判定剧季条目是否属于「特别篇 / Specials (Season 0)」。 */
fun LibraryItem.isSpecialsSeason(): Boolean {
    if (indexNumber != null) return indexNumber == 0
    if (parentIndexNumber == 0) return true
    val clean = name.trim()
    return clean.equals("Specials", ignoreCase = true) ||
        clean.equals("Season 0", ignoreCase = true) ||
        clean == "特别篇" ||
        clean == "特典" ||
        clean == "第 0 季" ||
        clean == "第0季" ||
        clean == "季 0"
}

/**
 * 智能选择剧集默认季：
 * 1. 若服务端 NextUp 指向了某季单集，优先命中该在追季；
 * 2. 否则跳过 `Season 0 / 特别篇`，优先选择首个尚未全部看完的正片季（跨季追剧直达在追季）；
 * 3. 若正片季均已看完则选第 1 个正片季；仅当全剧只有特别篇时才回退特别篇。
 */
fun selectPreferredInitialSeason(
    seasons: List<LibraryItem>,
    nextUpEpisode: LibraryItem? = null,
): LibraryItem? {
    if (seasons.isEmpty()) return null
    if (nextUpEpisode != null) {
        val byId = nextUpEpisode.seasonId?.takeIf { it.isNotBlank() }?.let { sid ->
            seasons.firstOrNull { it.id == sid }
        }
        if (byId != null) return byId
        val byIdx = nextUpEpisode.parentIndexNumber?.let { sNum ->
            seasons.firstOrNull { it.indexNumber == sNum }
        }
        if (byIdx != null) return byIdx
    }
    val regularSeasons = seasons.filterNot { it.isSpecialsSeason() }
    val pool = regularSeasons.ifEmpty { seasons }
    return pool.firstOrNull { !it.userDataPlayed } ?: pool.firstOrNull()
}

/** 解析详情页「当前在看」与续播目标单集：优先最新播放集，若已完播则顺延到下一未看集。 */
fun resolveCurrentWatchingEpisode(
    episodes: List<LibraryItem>,
    currentItem: LibraryItem?,
    lastPlayedEpisodeId: String?,
): LibraryItem? {
    if (episodes.isEmpty()) return currentItem?.takeIf { it.type == ItemType.EPISODE }
    if (lastPlayedEpisodeId != null) {
        val idx = episodes.indexOfFirst { it.id == lastPlayedEpisodeId }
        if (idx >= 0) {
            val playedEp = episodes[idx]
            val inProgress = !playedEp.userDataPlayed && (playedEp.playbackPositionTicks ?: 0L) > 0L
            if (inProgress) return playedEp
            if (playedEp.userDataPlayed) {
                return episodes.drop(idx + 1).firstOrNull { !it.userDataPlayed }
                    ?: episodes.firstOrNull { !it.userDataPlayed && (it.playbackPositionTicks ?: 0L) > 0L }
                    ?: episodes.firstOrNull { !it.userDataPlayed }
                    ?: playedEp
            }
            return playedEp
        }
    }
    if (currentItem?.type == ItemType.EPISODE) {
        val curEp = episodes.firstOrNull { it.id == currentItem.id }
        if (curEp != null && !curEp.userDataPlayed && (curEp.playbackPositionTicks ?: 0L) > 0L) {
            return curEp
        }
    }
    return episodes.firstOrNull { !it.userDataPlayed && (it.playbackPositionTicks ?: 0L) > 0L }
        ?: episodes.firstOrNull { !it.userDataPlayed }
        ?: currentItem?.takeIf { it.type == ItemType.EPISODE }?.let { c ->
            episodes.firstOrNull { it.id == c.id } ?: c
        }
        ?: episodes.firstOrNull()
}

/** 切换详情页当前单集时保留剧集级展示信息（背景图、Logo、演职员、评分与外部 ID）。 */
fun syncCurrentEpisodeMetadata(
    current: LibraryItem,
    targetEpisode: LibraryItem,
): LibraryItem = targetEpisode.copy(
    seriesId = targetEpisode.seriesId?.takeIf { it.isNotBlank() } ?: current.seriesId,
    seriesName = targetEpisode.seriesName?.takeIf { it.isNotBlank() } ?: current.seriesName,
    seasonName = targetEpisode.seasonName?.takeIf { it.isNotBlank() }
        ?: current.seasonName?.takeIf { !it.isBlank() && current.seasonId != null && current.seasonId == targetEpisode.seasonId },
    overview = targetEpisode.overview?.takeIf { it.isNotBlank() } ?: current.overview,
    genres = targetEpisode.genres.ifEmpty { current.genres },
    communityRating = targetEpisode.communityRating ?: current.communityRating,
    criticRating = targetEpisode.criticRating ?: current.criticRating,
    studios = targetEpisode.studios.ifEmpty { current.studios },
    officialRating = targetEpisode.officialRating ?: current.officialRating,
    backdropUrl = targetEpisode.backdropUrl ?: current.backdropUrl,
    logoUrl = targetEpisode.logoUrl ?: current.logoUrl,
    castMembers = targetEpisode.castMembers.ifEmpty { current.castMembers },
    people = targetEpisode.people.ifEmpty { current.people },
    year = current.year ?: targetEpisode.year,
    imdbId = current.imdbId ?: targetEpisode.imdbId,
    tmdbId = current.tmdbId ?: targetEpisode.tmdbId,
    doubanId = current.doubanId ?: targetEpisode.doubanId,
    mediaVersions = if (targetEpisode.id == current.id && targetEpisode.mediaVersions.isEmpty()) {
        current.mediaVersions
    } else {
        targetEpisode.mediaVersions
    },
)

/** 解析弹幕检索用的原片名与季名：单集绝不误用单集自身 OriginalTitle，仅复用所属 Series 的 OriginalTitle。 */
fun resolveDanmakuMeta(
    item: LibraryItem,
    currentItem: LibraryItem?,
    seasons: List<LibraryItem>,
): Pair<String?, String?> {
    val resolvedSeasonName = if (item.type == ItemType.EPISODE) {
        item.seasonName?.takeIf { it.isNotBlank() }
            ?: seasons.firstOrNull { s ->
                (!item.seasonId.isNullOrBlank() && s.id == item.seasonId) ||
                    (item.parentIndexNumber != null && s.indexNumber == item.parentIndexNumber)
            }?.name?.takeIf { it.isNotBlank() }
    } else {
        null
    }
    val resolvedOriginalTitle = when (item.type) {
        ItemType.MOVIE -> item.originalTitle?.takeIf { it.isNotBlank() }
        ItemType.EPISODE -> {
            val matchedSeries = currentItem?.takeIf {
                it.type == ItemType.SERIES && !item.seriesId.isNullOrBlank() && it.id == item.seriesId
            }
            matchedSeries?.originalTitle?.takeIf { it.isNotBlank() }
        }
        else -> item.originalTitle?.takeIf { it.isNotBlank() }
    }
    return resolvedOriginalTitle to resolvedSeasonName
}

internal fun app.cineark.tv.core.player.db.PlaybackPosition.hasPriorityOver(remoteTime: Long?): Boolean =
    pendingId != null && (playedChangePending || remoteTime == null || remoteTime <= lastPlayed)

/** 合并本地 Room 续播进度到媒体条目：仅当条目未标已看、本地未完播且服务端未返回有效进度时补齐。 */
fun mergeLocalPlaybackProgress(
    item: LibraryItem,
    localPos: app.cineark.tv.core.player.db.PlaybackPosition?,
): LibraryItem {
    if (localPos != null && localPos.hasPriorityOver(item.lastPlayedMs)) {
        return item.copy(
            playbackPositionTicks = localPos.positionMs.takeIf { it > 0 && !localPos.watched }?.times(10_000L),
            userDataPlayed = localPos.watched,
            lastPlayedMs = localPos.lastPlayed,
        )
    }
    if (localPos == null || item.userDataPlayed || localPos.watched) return item
    if ((item.playbackPositionTicks ?: 0L) > 0L || localPos.positionMs <= 0L) return item
    return item.copy(
        playbackPositionTicks = localPos.positionMs * 10_000L,
        runTicks = item.runTicks ?: localPos.durationMs.takeIf { it > 0L }?.let { it * 10_000L },
    )
}

/** 从分集列表与本地续播记录中推断最近一次未完播的单集 ID（供重进剧集详情时定位「当前在看」）。 */
fun inferLatestLocalEpisodeId(
    episodes: List<LibraryItem>,
    localPositions: Map<String, app.cineark.tv.core.player.db.PlaybackPosition>,
): String? = episodes
    .filter { !it.userDataPlayed && (it.playbackPositionTicks ?: 0L) > 0L }
    .mapNotNull { ep ->
        val lp = localPositions[ep.id]?.takeIf { !it.watched && it.lastPlayed > 0L } ?: return@mapNotNull null
        ep.id to lp.lastPlayed
    }
    .maxByOrNull { it.second }
    ?.first
