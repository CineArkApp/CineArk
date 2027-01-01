package app.cineark.tv.feature.details

import app.cineark.tv.core.player.db.PlaybackPosition
import app.cineark.tv.core.player.db.PlaybackPositionDao
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.server.resolveCurrentWatchingEpisode
import app.cineark.tv.feature.server.selectPreferredInitialSeason
import app.cineark.tv.feature.server.syncCurrentEpisodeMetadata
import app.cineark.tv.feature.server.mergeLocalPlaybackProgress
import app.cineark.tv.feature.server.inferLatestLocalEpisodeId

/**
 * 详情页季集加载器：独占维护 `episodesJob` 与 `episodeGeneration`，
 * 负责季列表拉取、选季、分集本地进度合并、整剧预览集解析与播后刷新。
 */
internal class DetailsEpisodeLoader(
    private val serverRepository: () -> ServerRepository,
    private val playbackPositionDao: () -> PlaybackPositionDao,
    private val scope: CoroutineScope,
    private val readDetails: () -> DetailsUiState,
    private val updateDetails: ((DetailsUiState) -> DetailsUiState) -> Unit,
    private val currentEpoch: () -> Long,
    private val detailServer: () -> MediaServer?,
    private val currentSessionItemSeriesId: () -> String?,
) {
    private var episodesJob: Job? = null
    private var previewJob: Job? = null
    // 选季、详情和播放回调都可能补充分集。离开详情或重新选季时，旧请求一并失效。
    private var episodeGeneration = 0L

    /** 统一的分集失效入口：递增代次并取消进行中的选季加载任务。 */
    fun cancelEpisodes() {
        episodeGeneration++
        episodesJob?.cancel()
        previewJob?.cancel()
    }

    /** 详情页：载入剧集的季列表（series 类型条目）并智能定位在追季（跳过 Season 0 特别篇与已看完季）。 */
    fun loadSeasons(seriesId: String) {
        val cur = readDetails()
        if (cur.currentItem?.id == seriesId && cur.seasons.isNotEmpty() && cur.episodes.isNotEmpty()) {
            return
        }
        val server = detailServer() ?: return
        val generation = episodeGeneration
        scope.launch {
            val epoch = currentEpoch()
            val repo = serverRepository()
            val (list, nextUpHint) = coroutineScope {
                val seasonsDef = async { runCatching { repo.seasons(server, seriesId) }.getOrDefault(emptyList()) }
                val nextUpDef = async { runCatching { repo.nextUpItems(server, limit = 1, seriesId = seriesId).firstOrNull() }.getOrNull() }
                seasonsDef.await() to nextUpDef.await()
            }
            if (generation != episodeGeneration || epoch != currentEpoch() ||
                detailServer()?.id != server.id || readDetails().currentItem?.id != seriesId
            ) return@launch
            val preferred = selectPreferredInitialSeason(list, nextUpHint)
            updateDetails { state ->
                state.copy(
                    seasons = list,
                    selectedSeasonId = preferred?.id,
                    lastPlayedEpisodeId = state.lastPlayedEpisodeId ?: nextUpHint?.id,
                )
            }
            if (preferred != null) loadEpisodes(preferred.id, seriesId)
        }
    }

    /** 详情页/播放页抽屉：切换季并载入该季集列表。 */
    fun selectSeason(seasonId: String) {
        updateDetails { it.copy(selectedSeasonId = seasonId) }
        val cur = readDetails().currentItem
        val seriesId = cur?.seriesId
            ?: currentSessionItemSeriesId()
            ?: cur?.id?.takeIf { cur.type == ItemType.SERIES }
        loadEpisodes(seasonId, seriesId)
    }

    /** 详情页手机端单击分集卡/网格：同步预览集并在缺少完整片源/音轨信息时按需补拉该集详情。 */
    fun previewEpisode(ep: LibraryItem) {
        previewJob?.cancel()
        updateDetails { it.copy(detailsPreviewEpisode = ep) }
        val needsDetail = ep.mediaVersions.isEmpty() || ep.mediaVersions.all { it.audioTracks.isEmpty() }
        if (!needsDetail) return
        val server = detailServer() ?: return
        val epoch = currentEpoch()
        val generation = episodeGeneration
        val targetItemId = readDetails().currentItem?.id
        previewJob = scope.launch {
            val fetched = runCatching { serverRepository().itemDetail(server, ep.id) }.getOrNull() ?: return@launch
            ensureActive()
            if (epoch != currentEpoch() || generation != episodeGeneration) return@launch
            if (readDetails().currentItem?.id != targetItemId) return@launch
            val detailed = if (!fetched.userDataPlayed &&
                (fetched.playbackPositionTicks ?: 0L) <= 0L &&
                (ep.playbackPositionTicks ?: 0L) > 0L
            ) {
                fetched.copy(playbackPositionTicks = ep.playbackPositionTicks)
            } else {
                fetched
            }
            updateDetails { state ->
                if (state.detailsPreviewEpisode?.id != ep.id) state
                else state.copy(
                    detailsPreviewEpisode = detailed,
                    episodes = state.episodes.map { existing ->
                        if (existing.id == detailed.id) detailed else existing
                    },
                )
            }
        }
    }

    /** 整剧标记已看/未看后按当前选中季重新加载分集与预览集。 */
    fun reloadSelectedSeason(seriesId: String) {
        readDetails().selectedSeasonId?.let { sid -> loadEpisodes(sid, seriesId) }
    }

    /** 将服务端分集列表与本地 Room 续播进度及内存非零进度合并，避免短时观看被服务端 MinResumeDuration 清零。 */
    private suspend fun mergeEpisodesWithLocalPositions(
        serverId: String,
        serverEpisodes: List<LibraryItem>,
    ): Pair<List<LibraryItem>, String?> {
        if (serverEpisodes.isEmpty()) return emptyList<LibraryItem>() to null
        val dao = playbackPositionDao()
        val posMap = buildMap<String, PlaybackPosition> {
            serverEpisodes.map { it.id }.distinct().chunked(500).forEach { batch ->
                runCatching { dao.getByIds(serverId, batch) }
                    .getOrDefault(emptyList())
                    .forEach { put(it.itemId, it) }
            }
        }
        val memMap = readDetails().episodes.associateBy { it.id }
        val merged = serverEpisodes.map { srvEp ->
            val withDb = mergeLocalPlaybackProgress(srvEp, posMap[srvEp.id])
            val memEp = memMap[srvEp.id]
            if (!withDb.userDataPlayed &&
                (withDb.playbackPositionTicks ?: 0L) <= 0L &&
                memEp != null &&
                !memEp.userDataPlayed &&
                (memEp.playbackPositionTicks ?: 0L) > 0L
            ) {
                withDb.copy(
                    playbackPositionTicks = memEp.playbackPositionTicks,
                    runTicks = withDb.runTicks ?: memEp.runTicks,
                )
            } else {
                withDb
            }
        }
        return merged to inferLatestLocalEpisodeId(merged, posMap)
    }

    /** 详情页：载入某季集列表，并为整部剧详情页自动解析待播集的片源与音轨信息。 */
    private fun loadEpisodes(seasonId: String, seriesId: String? = null) {
        val server = detailServer() ?: return
        val epoch = currentEpoch()
        cancelEpisodes()
        val generation = episodeGeneration
        fun stillSelected(): Boolean {
            val state = readDetails()
            val item = state.currentItem
            val currentSeries = item?.seriesId ?: item?.id?.takeIf { item.type == ItemType.SERIES }
            return generation == episodeGeneration && epoch == currentEpoch() &&
                detailServer()?.id == server.id && state.selectedSeasonId == seasonId &&
                (currentSeries == null || currentSeries == seriesId)
        }
        episodesJob = scope.launch {
            val repo = serverRepository()
            val list = runCatching { repo.episodes(server, seasonId, seriesId) }.getOrDefault(emptyList())
            ensureActive()
            if (!stillSelected()) return@launch
            val (mergedList, inferredLastPlayedId) = mergeEpisodesWithLocalPositions(server.id, list)
            ensureActive()
            if (!stillSelected()) return@launch
            val effectiveLastPlayedId = readDetails().lastPlayedEpisodeId
                ?: readDetails().currentItem?.takeIf { it.type == ItemType.EPISODE }?.id
                ?: inferredLastPlayedId
            updateDetails {
                it.copy(
                    episodes = mergedList,
                    lastPlayedEpisodeId = effectiveLastPlayedId,
                )
            }
            val cur = readDetails().currentItem
            if (cur?.type == ItemType.SERIES && mergedList.isNotEmpty()) {
                val candidate = resolveCurrentWatchingEpisode(mergedList, cur, effectiveLastPlayedId)
                if (candidate != null) {
                    val detailed = if (candidate.mediaVersions.isEmpty() || candidate.mediaVersions.all { it.audioTracks.isEmpty() }) {
                        val fetched = runCatching { repo.itemDetail(server, candidate.id) }.getOrNull()
                        if (fetched != null &&
                            !fetched.userDataPlayed &&
                            (fetched.playbackPositionTicks ?: 0L) <= 0L &&
                            (candidate.playbackPositionTicks ?: 0L) > 0L
                        ) {
                            fetched.copy(playbackPositionTicks = candidate.playbackPositionTicks)
                        } else {
                            fetched ?: candidate
                        }
                    } else candidate
                    ensureActive()
                    if (stillSelected() && readDetails().currentItem?.id == cur.id) {
                        updateDetails { it.copy(detailsPreviewEpisode = detailed) }
                    }
                }
            }
        }
    }

    /** 单集直达播放或打开详情时自动补拉同季选集列表，确保选集抽屉与自动连播可用。 */
    suspend fun ensureEpisodesLoadedForEpisode(server: MediaServer, ep: LibraryItem) {
        if (ep.type != ItemType.EPISODE) return
        if (readDetails().episodes.any { it.id == ep.id }) return
        val repo = serverRepository()
        val epoch = currentEpoch()
        val generation = episodeGeneration
        val initialItemId = readDetails().currentItem?.id
        val initialSeasonId = readDetails().selectedSeasonId
        fun stillCurrent(): Boolean = generation == episodeGeneration && epoch == currentEpoch() &&
            detailServer()?.id == server.id && readDetails().currentItem?.id == initialItemId &&
            readDetails().selectedSeasonId == initialSeasonId
        val seasonId = ep.seasonId?.takeIf { it.isNotBlank() }
        val seriesId = ep.seriesId?.takeIf { it.isNotBlank() }
        var loadedSeasons: List<LibraryItem> = emptyList()
        var resolvedSeasonId: String? = seasonId
        var eps: List<LibraryItem> = if (seasonId != null) {
            runCatching { repo.episodes(server, seasonId, seriesId) }.getOrDefault(emptyList())
        } else emptyList()
        if (seriesId != null && (eps.isEmpty() || readDetails().seasons.isEmpty())) {
            loadedSeasons = runCatching { repo.seasons(server, seriesId) }.getOrDefault(emptyList())
            if (eps.isEmpty() && loadedSeasons.isNotEmpty()) {
                val targetSeason = ep.parentIndexNumber?.let { sn ->
                    loadedSeasons.firstOrNull { it.indexNumber == sn || it.parentIndexNumber == sn }
                } ?: loadedSeasons.firstOrNull()
                if (targetSeason != null) {
                    resolvedSeasonId = targetSeason.id
                    eps = runCatching { repo.episodes(server, targetSeason.id, seriesId) }.getOrDefault(emptyList())
                }
            }
        }
        if (eps.isNotEmpty() && stillCurrent()) {
            val (mergedEps, inferredLastPlayedId) = mergeEpisodesWithLocalPositions(server.id, eps)
            if (!stillCurrent()) return
            updateDetails { cur ->
                cur.copy(
                    seasons = loadedSeasons.ifEmpty { cur.seasons },
                    selectedSeasonId = resolvedSeasonId ?: cur.selectedSeasonId,
                    episodes = mergedEps,
                    lastPlayedEpisodeId = cur.lastPlayedEpisodeId ?: inferredLastPlayedId,
                )
            }
        }
    }

    /** 播放上报落定后刷新当前详情页选集列表，确保分集已看/续播进度与服务器一致。 */
    suspend fun refreshSeriesEpisodesAfterPlayback(server: MediaServer, item: LibraryItem) {
        if (item.type != ItemType.EPISODE) return
        val epoch = currentEpoch()
        val generation = episodeGeneration
        if (detailServer()?.id != server.id) return
        val cur = readDetails()
        val targetSeasonId = cur.selectedSeasonId ?: item.seasonId ?: return
        val matchesCurrentSeries = cur.currentItem?.id == item.seriesId ||
            cur.currentItem?.seriesId == item.seriesId ||
            cur.episodes.any { it.id == item.id }
        if (!matchesCurrentSeries) return
        val repo = serverRepository()
        val refreshed = runCatching {
            repo.episodes(server, targetSeasonId, item.seriesId)
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return
        val latestState = readDetails()
        if (generation != episodeGeneration || latestState.selectedSeasonId != targetSeasonId) return
        val (mergedWithDb, _) = mergeEpisodesWithLocalPositions(server.id, refreshed)
        val localPlayedEp = latestState.episodes.firstOrNull { it.id == item.id }
        val mergedEpisodes = if (localPlayedEp != null &&
            !localPlayedEp.userDataPlayed &&
            (localPlayedEp.playbackPositionTicks ?: 0L) > 0L
        ) {
            mergedWithDb.map { srvEp ->
                if (srvEp.id == item.id && !srvEp.userDataPlayed && (srvEp.playbackPositionTicks ?: 0L) <= 0L) {
                    srvEp.copy(playbackPositionTicks = localPlayedEp.playbackPositionTicks)
                } else {
                    srvEp
                }
            }
        } else {
            mergedWithDb
        }
        val nextLastPlayedId = latestState.lastPlayedEpisodeId ?: item.id
        val activeEp = resolveCurrentWatchingEpisode(mergedEpisodes, latestState.currentItem, nextLastPlayedId)
        val nextCurrentItem = if (latestState.currentItem?.type == ItemType.EPISODE && activeEp != null) {
            syncCurrentEpisodeMetadata(latestState.currentItem, activeEp)
        } else latestState.currentItem
        val updatedPreview = if (latestState.currentItem?.type == ItemType.SERIES && activeEp != null) {
            val prev = latestState.detailsPreviewEpisode
            if (prev != null && prev.id == activeEp.id && activeEp.mediaVersions.isEmpty()) {
                activeEp.copy(mediaVersions = prev.mediaVersions)
            } else if (activeEp.mediaVersions.isEmpty() || activeEp.mediaVersions.all { it.audioTracks.isEmpty() }) {
                val fetchedDetail = runCatching { repo.itemDetail(server, activeEp.id) }.getOrNull()
                if (fetchedDetail != null &&
                    !fetchedDetail.userDataPlayed &&
                    (fetchedDetail.playbackPositionTicks ?: 0L) <= 0L &&
                    (activeEp.playbackPositionTicks ?: 0L) > 0L
                ) {
                    fetchedDetail.copy(playbackPositionTicks = activeEp.playbackPositionTicks)
                } else {
                    fetchedDetail ?: activeEp
                }
            } else activeEp
        } else {
            latestState.detailsPreviewEpisode?.let { prev ->
                mergedEpisodes.firstOrNull { it.id == prev.id } ?: prev
            }
        }
        val afterRefresh = readDetails()
        if (generation != episodeGeneration || epoch != currentEpoch() ||
            detailServer()?.id != server.id || afterRefresh.selectedSeasonId != targetSeasonId ||
            afterRefresh.currentItem?.id != latestState.currentItem?.id
        ) return
        updateDetails {
            it.copy(
                currentItem = nextCurrentItem,
                episodes = mergedEpisodes,
                lastPlayedEpisodeId = nextLastPlayedId,
                detailsPreviewEpisode = updatedPreview,
            )
        }
    }
}
