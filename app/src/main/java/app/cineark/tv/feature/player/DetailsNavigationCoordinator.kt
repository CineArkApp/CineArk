package app.cineark.tv.feature.player

import app.cineark.tv.core.data.home.ChartMediaType
import app.cineark.tv.core.data.home.ChartSource
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.player.db.PlaybackPosition
import app.cineark.tv.core.player.db.PlaybackPositionDao
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.feature.metadata.ExternalIds
import app.cineark.tv.feature.metadata.MetadataRepository
import app.cineark.tv.feature.metadata.Ratings
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
import app.cineark.tv.feature.metadata.providers.TmdbProvider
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

/**
 * 详情页与演职员页导航栈、季集加载、收藏/已看/续播清理及轻提示协调器。
 * 独占维护 `detailJob`、`personJob`、`episodesJob`、`currentDetailServer`、`detailBackStack` 与 `personBackStack`。
 * 跨领域任务取消顺序（搜索/跨服/预取）继续由 `MainViewModel` 门面编排。
 */
internal class DetailsNavigationCoordinator(
    private val serverRepository: () -> ServerRepository,
    private val metadataRepository: () -> MetadataRepository,
    private val playbackPositionDao: () -> PlaybackPositionDao,
    private val externalVideoProvider: () -> ExternalVideoProvider,
    private val settingsState: () -> AppSettingsStore.Settings,
    private val scope: CoroutineScope,
    private val readState: () -> MainUiState,
    private val updateState: ((MainUiState) -> MainUiState) -> Unit,
    private val currentEpoch: () -> Long,
    private val currentSessionItemSeriesId: () -> String?,
    private val onLoadFavorites: () -> Unit,
    private val onRefreshResumeFromServer: suspend (MediaServer) -> Unit,
    private val onSchedulePrefetch: (MediaServer, LibraryItem) -> Unit,
) {
    private data class DetailSnapshot(
        val detailServer: MediaServer?,
        val currentItem: LibraryItem?,
        val currentItemFavoriteOverride: Boolean?,
        val metadata: AggregatedMetadata?,
        val similarItems: List<LibraryItem>,
        val seasons: List<LibraryItem>,
        val episodes: List<LibraryItem>,
        val selectedSeasonId: String?,
        val lastPlayedEpisodeId: String? = null,
        val detailsPreviewEpisode: LibraryItem?,
        val externalVideos: List<ExternalVideoProvider.ExternalVideo>,
    )

    private var detailJob: Job? = null
    private var personJob: Job? = null
    private var episodesJob: Job? = null
    // 选季、详情和播放回调都可能补充分集。离开详情或重新选季时，旧请求一并失效。
    private var episodeGeneration = 0L
    private var detailsNoticeTick = 0
    private var currentDetailServer: MediaServer? = null
    private val detailBackStack = ArrayDeque<DetailSnapshot>()
    private val personBackStack = ArrayDeque<PersonDetailsState>()

    fun detailServer(): MediaServer? = currentDetailServer ?: readState().activeServer

    fun setDetailServer(server: MediaServer?) {
        if (detailServer() != server) cancelEpisodes()
        currentDetailServer = server
    }

    private fun cancelEpisodes() {
        episodeGeneration++
        episodesJob?.cancel()
    }

    fun onAccountSwitched() {
        clearNavigationSnapshots()
        currentDetailServer = null
    }

    /** 压入当前详情页快照（从详情跳转相似影片/演员作品前调用）。 */
    fun pushDetailSnapshot() {
        val st = readState()
        if (st.currentItem == null && st.metadata == null) return
        detailBackStack.addLast(
            DetailSnapshot(
                detailServer = currentDetailServer,
                currentItem = st.currentItem,
                currentItemFavoriteOverride = st.currentItemFavoriteOverride,
                metadata = st.metadata,
                similarItems = st.similarItems,
                seasons = st.seasons,
                episodes = st.episodes,
                selectedSeasonId = st.selectedSeasonId,
                lastPlayedEpisodeId = st.lastPlayedEpisodeId,
                detailsPreviewEpisode = st.detailsPreviewEpisode,
                externalVideos = st.externalVideos,
            ),
        )
    }

    /** 弹出并恢复上一级详情页快照；栈空返回 false。 */
    fun popDetailSnapshot(): Boolean {
        cancelPendingDetailLoad()
        val snap = detailBackStack.removeLastOrNull() ?: return false
        currentDetailServer = snap.detailServer
        updateState {
            it.copy(
                currentItem = snap.currentItem,
                currentItemFavoriteOverride = snap.currentItemFavoriteOverride,
                metadata = snap.metadata,
                similarItems = snap.similarItems,
                seasons = snap.seasons,
                episodes = snap.episodes,
                selectedSeasonId = snap.selectedSeasonId,
                lastPlayedEpisodeId = snap.lastPlayedEpisodeId,
                detailsPreviewEpisode = snap.detailsPreviewEpisode,
                externalVideos = snap.externalVideos,
                crossServerVersions = emptyList(),
                crossServerSearching = false,
                crossServerServerCount = 0,
                loading = false,
                error = null,
            )
        }
        return true
    }

    /** 压入当前演职员页快照（避免二级人物跳转丢失上级状态）。 */
    fun pushPersonSnapshot() {
        val cur = readState().personDetails ?: return
        personBackStack.addLast(cur)
    }

    /** 弹出并恢复上一级演职员页快照；栈空返回 false。 */
    fun popPersonSnapshot(): Boolean {
        personJob?.cancel()
        val snap = personBackStack.removeLastOrNull() ?: return false
        updateState { it.copy(personDetails = snap) }
        return true
    }

    /** 清空详情与演职员快照栈（resetTo / 切换账号时调用）。 */
    fun clearNavigationSnapshots() {
        cancelPendingDetailLoad()
        personJob?.cancel()
        detailBackStack.clear()
        personBackStack.clear()
    }

    /** 取消进行中的详情加载任务（从详情返回上一页时防旧请求回写覆盖）。 */
    fun cancelPendingDetailLoad() {
        detailJob?.cancel()
        cancelEpisodes()
    }

    private fun emitDetailsNotice(message: String) {
        detailsNoticeTick += 1
        updateState { it.copy(detailsNotice = detailsNoticeTick to message) }
    }

    /** 消费已展示的详情页一次性提示，防止切入其它剧集详情页时重复弹出。 */
    fun consumeDetailsNotice(tick: Int) {
        if (readState().detailsNotice?.first == tick) {
            updateState { it.copy(detailsNotice = null) }
        }
    }

    /** 收藏/取消收藏当前条目（详情页 ♡ 按钮）；成功后刷新收藏列表。 */
    fun toggleFavorite(onResult: (Boolean) -> Unit = {}) {
        val item = readState().currentItem ?: return
        toggleItemFavorite(item, onResult)
    }

    /** 收藏/取消收藏任意条目（详情页主体或选集长按菜单）；同步服务器并刷新状态。 */
    fun toggleItemFavorite(item: LibraryItem, onResult: (Boolean) -> Unit = {}) {
        val server = detailServer() ?: return
        scope.launch {
            val epoch = currentEpoch()
            val curBefore = readState()
            val isActive = server.id == curBefore.activeServer?.id
            val already = curBefore.itemFavoriteOverrides[item.id]
                ?: (if (item.id == curBefore.currentItem?.id) curBefore.currentItemFavoriteOverride else null)
                ?: (item.userDataFavorite || curBefore.favorites.any { it.id == item.id })
            val nextFav = !already
            val ok = runCatching { serverRepository().setFavorite(server, item.id, nextFav) }.getOrDefault(false)
            if (epoch != currentEpoch()) return@launch
            if (ok) {
                val updated = item.copy(userDataFavorite = nextFav)
                updateState { cur ->
                    val nextMap = cur.itemFavoriteOverrides.toMutableMap().apply {
                        put(item.id, nextFav)
                    }
                    cur.copy(
                        currentItem = if (cur.currentItem?.id == item.id) updated else cur.currentItem,
                        items = if (isActive) cur.items.map { if (it.id == item.id) it.copy(userDataFavorite = nextFav) else it } else cur.items,
                        episodes = cur.episodes.map { if (it.id == item.id) it.copy(userDataFavorite = nextFav) else it },
                        detailsPreviewEpisode = cur.detailsPreviewEpisode?.let { prev ->
                            if (prev.id == item.id) prev.copy(userDataFavorite = nextFav) else prev
                        },
                        itemFavoriteOverrides = nextMap,
                        currentItemFavoriteOverride = if (item.id == cur.currentItem?.id) {
                            nextFav
                        } else {
                            cur.currentItemFavoriteOverride
                        },
                    )
                }
                if (isActive) onLoadFavorites()
                if (shouldEmitDetailsNoticeForItem(item, readState().currentItem)) {
                    emitDetailsNotice(if (nextFav) "已加入收藏" else "已取消收藏")
                }
            } else {
                if (shouldEmitDetailsNoticeForItem(item, readState().currentItem)) {
                    emitDetailsNotice("收藏失败")
                }
            }
            onResult(ok)
        }
    }

    /** 详情页：载入剧集的季列表（series 类型条目）并默认选第一季。 */
    fun loadSeasons(seriesId: String) {
        val cur = readState()
        if (cur.currentItem?.id == seriesId && cur.seasons.isNotEmpty() && cur.episodes.isNotEmpty()) {
            return
        }
        val server = detailServer() ?: return
        val generation = episodeGeneration
        scope.launch {
            val epoch = currentEpoch()
            val list = runCatching { serverRepository().seasons(server, seriesId) }.getOrDefault(emptyList())
            if (generation != episodeGeneration || epoch != currentEpoch() ||
                detailServer()?.id != server.id || readState().currentItem?.id != seriesId
            ) return@launch
            val first = list.firstOrNull()
            updateState { it.copy(seasons = list, selectedSeasonId = first?.id) }
            if (first != null) loadEpisodes(first.id, seriesId)
        }
    }

    /** 详情页/播放页抽屉：切换季并载入该季集列表。 */
    fun selectSeason(seasonId: String) {
        updateState { it.copy(selectedSeasonId = seasonId) }
        val cur = readState().currentItem
        val seriesId = cur?.seriesId
            ?: currentSessionItemSeriesId()
            ?: cur?.id?.takeIf { cur.type == ItemType.SERIES }
        loadEpisodes(seasonId, seriesId)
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
        val memMap = readState().episodes.associateBy { it.id }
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
            val state = readState()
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
            val effectiveLastPlayedId = readState().lastPlayedEpisodeId ?: inferredLastPlayedId
            updateState {
                it.copy(
                    episodes = mergedList,
                    lastPlayedEpisodeId = effectiveLastPlayedId,
                )
            }
            val cur = readState().currentItem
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
                    if (stillSelected() && readState().currentItem?.id == cur.id) {
                        updateState { it.copy(detailsPreviewEpisode = detailed) }
                    }
                }
            }
        }
    }

    /** 详情页和深链共用目标切换，避免将上一个条目的季集或版本带入新播放。 */
    fun prepareItem(server: MediaServer?, item: LibraryItem) {
        currentDetailServer = server
        updateState {
            it.copy(
                currentItem = item,
                currentItemFavoriteOverride = null,
                metadata = null,
                similarItems = emptyList(),
                seasons = emptyList(),
                episodes = emptyList(),
                selectedSeasonId = null,
                lastPlayedEpisodeId = null,
                detailsPreviewEpisode = null,
                detailsNotice = null,
                externalVideos = emptyList(),
                crossServerVersions = emptyList(),
                crossServerSearching = false,
                crossServerServerCount = 0,
                loading = true,
                error = null,
            )
        }
    }

    /** 在指定服务器上加载条目详情（由门面先取消旧任务）。 */
    fun loadItemOnServer(
        targetServer: MediaServer?,
        item: LibraryItem,
        fromCrossServer: Boolean = true,
    ) {
        val server = targetServer ?: readState().activeServer
        val epoch = currentEpoch()
        prepareItem(server, item)
        detailJob = scope.launch {
            val repo = serverRepository()
            val metaRepo = metadataRepository()
            val isRemoteServer = fromCrossServer && server != null && server.id != readState().activeServer?.id
            coroutineScope {
                val detailDef = async {
                    if (server != null) runCatching { repo.itemDetail(server, item.id) }.getOrNull() else null
                }
                val initialSimilarTargetId = resolveSimilarTargetId(item)
                val initialSimilarDef = async {
                    if (server != null) {
                        runCatching { repo.similarItems(server, initialSimilarTargetId, 12) }
                            .getOrDefault(emptyList())
                    } else emptyList()
                }
                val favOverrideDef = async {
                    if (isRemoteServer) {
                        runCatching { repo.favorites(server!!).any { it.id == item.id } }.getOrNull()
                    } else null
                }
                // 先等待单条详情补齐 ProviderIds/评分/类型（绝不让 null 覆盖原有的 communityRating 等字段）。
                val fullItem = detailDef.await()
                val mergedSelf = if (fullItem != null) mergeLibraryItemPreservingExisting(item, fullItem) else item
                val seriesDetail = if (server != null && mergedSelf.type == ItemType.EPISODE && !mergedSelf.seriesId.isNullOrBlank()) {
                    runCatching { repo.itemDetail(server, mergedSelf.seriesId) }.getOrNull()
                } else null
                val finalItem = if (seriesDetail != null) {
                    mergedSelf.copy(
                        seriesName = mergedSelf.seriesName?.takeIf { it.isNotBlank() } ?: seriesDetail.name.takeIf { it.isNotBlank() },
                        overview = mergedSelf.overview?.takeIf { it.isNotBlank() } ?: seriesDetail.overview,
                        genres = mergedSelf.genres.ifEmpty { seriesDetail.genres },
                        communityRating = mergedSelf.communityRating ?: seriesDetail.communityRating,
                        criticRating = mergedSelf.criticRating ?: seriesDetail.criticRating,
                        studios = mergedSelf.studios.ifEmpty { seriesDetail.studios },
                        officialRating = mergedSelf.officialRating ?: seriesDetail.officialRating,
                        backdropUrl = mergedSelf.backdropUrl ?: seriesDetail.backdropUrl,
                        logoUrl = mergedSelf.logoUrl ?: seriesDetail.logoUrl,
                        castMembers = mergedSelf.castMembers.ifEmpty { seriesDetail.castMembers },
                        people = mergedSelf.people.ifEmpty { seriesDetail.people },
                        year = seriesDetail.year ?: mergedSelf.year,
                        imdbId = seriesDetail.imdbId ?: mergedSelf.imdbId,
                        tmdbId = seriesDetail.tmdbId ?: mergedSelf.tmdbId,
                        doubanId = seriesDetail.doubanId ?: mergedSelf.doubanId,
                    )
                } else mergedSelf
                val finalWithLocal = if (finalItem.type != ItemType.SERIES) {
                    val localPos = server?.let { runCatching { playbackPositionDao().get(it.id, finalItem.id) }.getOrNull() }
                    ensureActive()
                    mergeLocalPlaybackProgress(finalItem, localPos)
                } else {
                    finalItem
                }
                if (epoch != currentEpoch()) return@coroutineScope
                if (readState().currentItem?.id == item.id) {
                    updateState { it.copy(currentItem = finalWithLocal) }
                }
                if (server != null && finalItem.type == ItemType.EPISODE) {
                    launch { ensureEpisodesLoadedForEpisode(server, finalItem) }
                }
                // 相似推荐独立异步落地：单集改用 seriesId，空结果按同类型/全库兜底，不被慢速外部元数据请求阻塞。
                if (server != null) {
                    launch {
                        val targetId = resolveSimilarTargetId(finalItem)
                        val excludeIds = setOfNotNull(finalItem.id, finalItem.seriesId, item.id)
                        val directHits = if (targetId == initialSimilarTargetId) {
                            initialSimilarDef.await()
                        } else {
                            initialSimilarDef.cancel()
                            runCatching { repo.similarItems(server, targetId, 12) }
                                .getOrDefault(emptyList())
                        }.filterNot { it.id in excludeIds }.distinctBy { it.id }
                        val similar = if (directHits.isNotEmpty()) {
                            directHits.take(12)
                        } else {
                            repo.similarItemsWithFallback(
                                server = server,
                                itemId = "",
                                genres = finalItem.genres,
                                types = resolveSimilarFallbackTypes(finalItem.type),
                                excludeIds = excludeIds,
                                limit = 12,
                            )
                        }
                        if (epoch == currentEpoch() && readState().currentItem?.id == item.id) {
                            updateState { it.copy(similarItems = similar) }
                        }
                    }
                } else {
                    initialSimilarDef.cancel()
                }
                // 携带精确 ProviderIds/类型/年份/类型标签并发拉取公开免登录多源评分（豆瓣/IMDb/烂番茄/Bangumi/TMDB）。
                val isTv = finalItem.type == ItemType.SERIES || finalItem.type == ItemType.EPISODE || finalItem.type == ItemType.SEASON
                val enabledSources = AppSettingsStore.parseRatingSources(settingsState().ratingSources)
                val mdDef = async {
                    val queryName = finalItem.seriesName?.takeIf { it.isNotBlank() } ?: finalItem.name
                    val tmdbLong = finalItem.tmdbId?.toLongOrNull()
                    var md = runCatching {
                        metaRepo.fetchForItem(
                            title = queryName,
                            year = finalItem.year,
                            isTv = isTv,
                            imdbId = finalItem.imdbId,
                            tmdbId = tmdbLong,
                            doubanId = finalItem.doubanId,
                            genres = finalItem.genres,
                            enabledRatingSources = enabledSources,
                        )
                    }.getOrNull()
                    if (md == null && finalItem.type != ItemType.EPISODE) {
                        val clean = finalItem.name.replace(
                            Regex("^\\s*(s\\d{1,2}\\s*e\\d{1,3}[-·]?\\s*|第\\s*\\d+\\s*[集话話话][-·:：]?\\s*)", RegexOption.IGNORE_CASE),
                            "",
                        ).trim()
                        if (clean.isNotBlank() && clean != queryName) {
                            md = runCatching {
                                metaRepo.fetchForItem(
                                    title = clean,
                                    year = finalItem.year,
                                    isTv = isTv,
                                    imdbId = finalItem.imdbId,
                                    tmdbId = tmdbLong,
                                    doubanId = finalItem.doubanId,
                                    genres = finalItem.genres,
                                    enabledRatingSources = enabledSources,
                                )
                            }.getOrNull()
                        }
                    }
                    md
                }
                val favOverride = favOverrideDef.await()
                val rawMd = mdDef.await()
                ensureActive()
                if (epoch != currentEpoch()) return@coroutineScope
                val serverCast = finalItem.castMembers
                val cleanedRawMd = rawMd?.let { r ->
                    val ov = r.overview.orEmpty()
                    if (isWikipediaDisambiguation(null, ov)) {
                        r.copy(overview = finalItem.overview)
                    } else if (!finalItem.overview.isNullOrBlank() && r.externalIds.tmdb?.contains("wikipedia.org") == true) {
                        r.copy(overview = finalItem.overview)
                    } else r
                }
                val md = when {
                    cleanedRawMd != null -> cleanedRawMd.copy(cast = mergeCastMembers(cleanedRawMd.cast, serverCast))
                    serverCast.isNotEmpty() || !finalItem.overview.isNullOrBlank() -> AggregatedMetadata(
                        title = if (finalItem.type == ItemType.EPISODE && !finalItem.seriesName.isNullOrBlank()) finalItem.seriesName else finalItem.name,
                        year = finalItem.year,
                        overview = finalItem.overview,
                        cast = serverCast,
                    )
                    else -> null
                }
                if (readState().currentItem?.id == item.id) {
                    updateState {
                        it.copy(
                            currentItemFavoriteOverride = favOverride,
                            metadata = md,
                            loading = false,
                            error = if (md == null && fullItem == null) "未匹配到元数据" else null,
                        )
                    }
                    if (settingsState().mediaPrefetch && server != null) {
                        onSchedulePrefetch(server, finalItem)
                    }
                }
            }
        }
    }

    /** 标记/取消已看当前条目（详情页 ✓ 按钮）；同步服务器并刷新续播列表。 */
    fun togglePlayed(onResult: (Boolean) -> Unit = {}) {
        val item = readState().currentItem ?: return
        toggleItemPlayed(item, onResult)
    }

    /** 标记/取消已看任意条目（详情页主体或选集长按菜单）；同步更新剧集列表与续播状态。 */
    fun toggleItemPlayed(item: LibraryItem, onResult: (Boolean) -> Unit = {}) {
        val server = detailServer() ?: return
        val nextPlayed = !item.userDataPlayed
        scope.launch {
            val epoch = currentEpoch()
            val ok = runCatching { serverRepository().setPlayed(server, item.id, nextPlayed) }.getOrDefault(false)
            if (epoch != currentEpoch()) return@launch
            if (ok) {
                val updated = item.copy(
                    userDataPlayed = nextPlayed,
                    playbackPositionTicks = if (nextPlayed) null else item.playbackPositionTicks,
                )
                val isSeries = item.type == ItemType.SERIES
                val dao = playbackPositionDao()
                if (isSeries) {
                    readState().episodes.forEach { ep ->
                        runCatching { dao.delete(server.id, ep.id) }
                    }
                } else {
                    runCatching { dao.delete(server.id, item.id) }
                }
                if (epoch != currentEpoch()) return@launch
                updateState { cur ->
                    cur.copy(
                        currentItem = if (cur.currentItem?.id == item.id) updated else cur.currentItem,
                        items = if (server.id == cur.activeServer?.id) {
                            cur.items.map { if (it.id == item.id) updated else it }
                        } else cur.items,
                        episodes = when {
                            isSeries -> cur.episodes.map {
                                it.copy(
                                    userDataPlayed = nextPlayed,
                                    playbackPositionTicks = if (nextPlayed) null else it.playbackPositionTicks,
                                )
                            }
                            else -> cur.episodes.map { if (it.id == item.id) updated else it }
                        },
                        detailsPreviewEpisode = cur.detailsPreviewEpisode?.let { prev ->
                            if (prev.id == item.id || isSeries) {
                                prev.copy(
                                    userDataPlayed = nextPlayed,
                                    playbackPositionTicks = if (nextPlayed) null else prev.playbackPositionTicks,
                                )
                            } else prev
                        },
                    )
                }
                if (isSeries) {
                    readState().selectedSeasonId?.let { sid -> loadEpisodes(sid, item.id) }
                }
                if (server.id == readState().activeServer?.id) {
                    onRefreshResumeFromServer(server)
                }
                if (shouldEmitDetailsNoticeForItem(item, readState().currentItem)) {
                    emitDetailsNotice(if (nextPlayed) "已标为已看" else "已标为未看")
                }
            } else {
                if (shouldEmitDetailsNoticeForItem(item, readState().currentItem)) {
                    emitDetailsNotice("状态更新失败")
                }
            }
            onResult(ok)
        }
    }

    /** 打开演职员详情页：优先按 serverPersonId/名字查询服务器作品（电影/剧集 + 单集），并用 TMDB 人物信息补全简介与代表作。 */
    fun openPerson(member: CastMember) {
        val server = detailServer()
        val epoch = currentEpoch()
        personJob?.cancel()
        updateState {
            it.copy(
                personDetails = PersonDetailsState(
                    member = member,
                    loading = true,
                    server = server,
                ),
            )
        }
        personJob = scope.launch {
            val repo = serverRepository()
            val metaRepo = metadataRepository()
            coroutineScope {
                val resolvedPidDef = async {
                    if (server == null) null
                    else member.serverPersonId?.takeIf { it.isNotBlank() }
                        ?: runCatching { repo.findPersonId(server, member.name) }.getOrNull()
                }
                val tmdbDef = async {
                    runCatching { metaRepo.fetchPersonDetail(member.tmdbPersonId, member.name) }.getOrNull()
                }
                val pid = resolvedPidDef.await()
                val itemsDef = async {
                    if (server != null && pid != null) {
                        runCatching { repo.personItems(server, pid, member.name) }.getOrDefault(emptyList())
                    } else emptyList()
                }
                val infoDef = async {
                    if (server != null && pid != null) {
                        runCatching { repo.personInfo(server, pid) }.getOrNull()
                    } else null
                }
                val serverItems = itemsDef.await()
                val serverInfo = infoDef.await()
                val tmdbDetail = tmdbDef.await()
                ensureActive()
                if (epoch != currentEpoch()) return@coroutineScope
                val works = serverItems.filter { it.type == ItemType.MOVIE || it.type == ItemType.SERIES }.distinctBy { it.id }
                val eps = serverItems.filter { it.type == ItemType.EPISODE }.distinctBy { it.id }
                val updatedMember = member.copy(
                    profileUrl = member.profileUrl ?: serverInfo?.imageUrl ?: tmdbDetail?.profileUrl,
                    serverPersonId = member.serverPersonId ?: pid,
                    tmdbPersonId = member.tmdbPersonId ?: tmdbDetail?.id,
                )
                updateState {
                    it.copy(
                        personDetails = PersonDetailsState(
                            member = updatedMember,
                            biography = serverInfo?.overview ?: tmdbDetail?.biography,
                            birthDate = serverInfo?.birthDate ?: tmdbDetail?.birthday,
                            deathDate = serverInfo?.deathDate ?: tmdbDetail?.deathday,
                            birthPlace = serverInfo?.birthPlace ?: tmdbDetail?.placeOfBirth,
                            works = works,
                            episodes = eps,
                            tmdbCredits = if (works.isEmpty() && eps.isEmpty()) tmdbDetail?.credits.orEmpty() else emptyList(),
                            loading = false,
                            server = server,
                        ),
                    )
                }
            }
        }
    }

    /** 删除「继续观看」记录（长按菜单「删除该继续播放」）：重置服务器续播位置并清本地进度。 */
    fun removeFromResume(item: LibraryItem) {
        val server = readState().activeServer ?: return
        val epoch = currentEpoch()
        updateState { cur ->
            cur.copy(resumeItems = cur.resumeItems.filterNot { it.id == item.id })
        }
        scope.launch {
            val repo = serverRepository()
            // Emby/Jellyfin 清除续播位置标准做法：先置已看再置未看以归零 PlaybackPositionTicks。
            runCatching {
                repo.setPlayed(server, item.id, true)
                repo.setPlayed(server, item.id, false)
                playbackPositionDao().upsert(
                    PlaybackPosition(
                        itemId = item.id,
                        serverId = server.id,
                        positionMs = 0L,
                        durationMs = (item.runTicks ?: 0L) / 10_000L,
                        watched = false,
                    ),
                )
            }
            if (epoch == currentEpoch()) {
                onRefreshResumeFromServer(server)
            }
        }
    }

    /** 单集直达播放或打开详情时自动补拉同季选集列表，确保选集抽屉与自动连播可用。 */
    suspend fun ensureEpisodesLoadedForEpisode(server: MediaServer, ep: LibraryItem) {
        if (ep.type != ItemType.EPISODE) return
        if (readState().episodes.any { it.id == ep.id }) return
        val repo = serverRepository()
        val epoch = currentEpoch()
        val generation = episodeGeneration
        val initialItemId = readState().currentItem?.id
        val initialSeasonId = readState().selectedSeasonId
        fun stillCurrent(): Boolean = generation == episodeGeneration && epoch == currentEpoch() &&
            detailServer()?.id == server.id && readState().currentItem?.id == initialItemId &&
            readState().selectedSeasonId == initialSeasonId
        val seasonId = ep.seasonId?.takeIf { it.isNotBlank() }
        val seriesId = ep.seriesId?.takeIf { it.isNotBlank() }
        var loadedSeasons: List<LibraryItem> = emptyList()
        var resolvedSeasonId: String? = seasonId
        var eps: List<LibraryItem> = if (seasonId != null) {
            runCatching { repo.episodes(server, seasonId, seriesId) }.getOrDefault(emptyList())
        } else emptyList()
        if (seriesId != null && (eps.isEmpty() || readState().seasons.isEmpty())) {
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
            updateState { cur ->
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
        val cur = readState()
        val targetSeasonId = cur.selectedSeasonId ?: item.seasonId ?: return
        val matchesCurrentSeries = cur.currentItem?.id == item.seriesId ||
            cur.currentItem?.seriesId == item.seriesId ||
            cur.episodes.any { it.id == item.id }
        if (!matchesCurrentSeries) return
        val repo = serverRepository()
        val refreshed = runCatching {
            repo.episodes(server, targetSeasonId, item.seriesId)
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return
        val latestState = readState()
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
        val afterRefresh = readState()
        if (generation != episodeGeneration || epoch != currentEpoch() ||
            detailServer()?.id != server.id || afterRefresh.selectedSeasonId != targetSeasonId ||
            afterRefresh.currentItem?.id != latestState.currentItem?.id
        ) return
        updateState {
            it.copy(
                currentItem = nextCurrentItem,
                episodes = mergedEpisodes,
                lastPlayedEpisodeId = nextLastPlayedId,
                detailsPreviewEpisode = updatedPreview,
            )
        }
    }

    /** 从搜索命中加载聚合元数据（调用前由门面取消搜索/详情/预取任务）。 */
    fun loadSearchHit(hit: TmdbProvider.SearchHit) {
        val epoch = currentEpoch()
        currentDetailServer = readState().activeServer
        detailJob = scope.launch {
            // 搜索结果无服务器流：清 currentItem，避免详情页误用上一个库条目的播放目标。
            updateState {
                it.copy(
                    metadata = null,
                    currentItem = null,
                    currentItemFavoriteOverride = null,
                    similarItems = emptyList(),
                    seasons = emptyList(),
                    episodes = emptyList(),
                    selectedSeasonId = null,
                    detailsNotice = null,
                    externalVideos = emptyList(),
                    loading = true,
                )
            }
            val metaRepo = metadataRepository()
            runCatching {
                val enabledSources = AppSettingsStore.parseRatingSources(settingsState().ratingSources)
                if (hit.mediaType == "wiki") {
                    metaRepo.fetchForItem(
                        title = hit.title,
                        year = hit.year,
                        isTv = null,
                        enabledRatingSources = enabledSources,
                    )
                } else if (hit.id > 0L) {
                    metaRepo.fetchForItem(
                        title = hit.title,
                        year = hit.year,
                        isTv = hit.mediaType == "tv",
                        tmdbId = hit.id,
                        enabledRatingSources = enabledSources,
                    )
                } else {
                    metaRepo.fetchForItem(
                        title = hit.title,
                        year = hit.year,
                        isTv = null,
                        enabledRatingSources = enabledSources,
                    )
                }
            }
                .onSuccess { md ->
                    ensureActive()
                    if (epoch != currentEpoch()) return@onSuccess
                    val active = readState().activeServer
                    updateState {
                        it.copy(
                            metadata = md,
                            loading = false,
                            error = if (md == null) "未匹配到元数据" else null,
                        )
                    }
                    if (active != null) {
                        val fallbackTypes = when (hit.mediaType) {
                            "tv" -> listOf(ItemType.SERIES)
                            "movie" -> listOf(ItemType.MOVIE)
                            else -> listOf(ItemType.MOVIE, ItemType.SERIES)
                        }
                        val sim = serverRepository().similarItemsWithFallback(
                            server = active,
                            itemId = "",
                            genres = md?.genres.orEmpty(),
                            types = fallbackTypes,
                            excludeIds = emptySet(),
                            limit = 12,
                        )
                        if (epoch == currentEpoch() && readState().currentItem == null && readState().metadata === md) {
                            updateState { it.copy(similarItems = sim) }
                        }
                    }
                }
                .onFailure { e ->
                    ensureActive()
                    if (epoch == currentEpoch()) {
                        updateState { it.copy(loading = false, error = e.message) }
                    }
                }
        }
    }

    /**
     * 加载首页 TMDB / 豆瓣公共榜单条目详情（调用前由门面取消搜索/预取/跨服/详情任务）：
     * 1) 立即展示榜单基础元信息，2) 并发拉取完整 TMDB/豆瓣/维基详情，3) 自动在已配置服务器中匹配可播放条目。
     */
    fun loadChartWork(work: ChartWork) {
        val snapshot = readState()
        val active = snapshot.activeServer
        val epoch = currentEpoch()
        currentDetailServer = active
        val initialMd = AggregatedMetadata(
            title = work.title,
            year = work.year,
            overview = work.overview,
            posterUrl = work.posterUrl,
            backdropUrl = work.backdropUrl ?: work.posterUrl,
            ratings = Ratings(
                tmdb = if (work.source == ChartSource.TMDB) work.rating else null,
                douban = if (work.source == ChartSource.DOUBAN) work.rating else null,
            ),
            externalIds = ExternalIds(
                tmdb = work.tmdbId?.toString(),
                douban = work.doubanId,
            ),
        )
        updateState {
            it.copy(
                currentItem = null,
                currentItemFavoriteOverride = null,
                metadata = initialMd,
                similarItems = emptyList(),
                seasons = emptyList(),
                episodes = emptyList(),
                selectedSeasonId = null,
                lastPlayedEpisodeId = null,
                detailsPreviewEpisode = null,
                detailsNotice = null,
                externalVideos = emptyList(),
                crossServerVersions = emptyList(),
                crossServerSearching = false,
                crossServerServerCount = 0,
                loading = true,
                error = null,
            )
        }
        val allServers = snapshot.servers
        val crossServer = settingsState().crossServerSearch
        detailJob = scope.launch {
            val repo = serverRepository()
            val metaRepo = metadataRepository()
            coroutineScope {
                val mdDef = async {
                    val enabledSources = AppSettingsStore.parseRatingSources(settingsState().ratingSources)
                    val fetched = runCatching {
                        metaRepo.fetchForItem(
                            title = work.title,
                            year = work.year,
                            isTv = work.mediaType == ChartMediaType.SERIES,
                            tmdbId = work.tmdbId,
                            doubanId = work.doubanId,
                            enabledRatingSources = enabledSources,
                        )
                    }.getOrNull()
                    if (fetched != null) {
                        fetched.copy(
                            overview = fetched.overview ?: work.overview,
                            posterUrl = fetched.posterUrl ?: work.posterUrl,
                            backdropUrl = fetched.backdropUrl ?: work.backdropUrl ?: fetched.posterUrl ?: work.posterUrl,
                            ratings = fetched.ratings.copy(
                                tmdb = fetched.ratings.tmdb ?: if (work.source == ChartSource.TMDB) work.rating else null,
                                douban = fetched.ratings.douban ?: if (work.source == ChartSource.DOUBAN) work.rating else null,
                            ),
                            externalIds = fetched.externalIds.copy(
                                tmdb = fetched.externalIds.tmdb ?: work.tmdbId?.toString(),
                                douban = fetched.externalIds.douban ?: work.doubanId,
                            ),
                        )
                    } else initialMd
                }
                val matchDef = async {
                    val searchServers = if (crossServer) {
                        val authed = allServers.filter { !it.accessToken.isNullOrBlank() }
                        if (active != null) listOf(active) + authed.filterNot { it.id == active.id } else authed
                    } else listOfNotNull(active)
                    var hitPair: Pair<MediaServer, LibraryItem>? = null
                    for (srv in searchServers) {
                        val candidates = runCatching { repo.search(srv, work.title, 15) }
                            .getOrDefault(emptyList())
                        val matched = matchServerItemForChartWork(work, candidates)
                        if (matched != null) {
                            val detail = runCatching { repo.itemDetail(srv, matched.id) }.getOrNull() ?: matched
                            hitPair = srv to detail
                            break
                        }
                    }
                    hitPair
                }

                val matchedPair = matchDef.await()
                ensureActive()
                if (epoch != currentEpoch()) return@coroutineScope
                if (matchedPair != null) {
                    val (matchedSrv, fullItem) = matchedPair
                    currentDetailServer = matchedSrv
                    val favOverride = if (matchedSrv.id != active?.id) {
                        runCatching { repo.favorites(matchedSrv).any { it.id == fullItem.id } }.getOrNull()
                    } else null
                    val similar = repo.similarItemsWithFallback(
                        server = matchedSrv,
                        itemId = resolveSimilarTargetId(fullItem),
                        genres = fullItem.genres,
                        types = resolveSimilarFallbackTypes(fullItem.type),
                        excludeIds = setOfNotNull(fullItem.id, fullItem.seriesId),
                        limit = 12,
                    )
                    ensureActive()
                    if (epoch != currentEpoch()) return@coroutineScope
                    updateState {
                        it.copy(
                            currentItem = fullItem,
                            currentItemFavoriteOverride = favOverride,
                            similarItems = similar,
                        )
                    }
                    if (settingsState().mediaPrefetch) {
                        onSchedulePrefetch(matchedSrv, fullItem)
                    }
                }
                val md = mdDef.await()
                ensureActive()
                if (epoch != currentEpoch()) return@coroutineScope
                updateState {
                    it.copy(
                        metadata = md,
                        loading = false,
                        error = null,
                    )
                }
                if (matchedPair == null && active != null) {
                    val chartTypes = if (work.mediaType == ChartMediaType.SERIES) {
                        listOf(ItemType.SERIES)
                    } else {
                        listOf(ItemType.MOVIE)
                    }
                    val fallbackSimilar = repo.similarItemsWithFallback(
                        server = active,
                        itemId = "",
                        genres = md.genres,
                        types = chartTypes,
                        excludeIds = emptySet(),
                        limit = 12,
                    )
                    if (epoch == currentEpoch() && readState().currentItem == null && readState().metadata === md) {
                        updateState { it.copy(similarItems = fallbackSimilar) }
                    }
                }
            }
        }
    }

    /** 载入外部视频（当前条目的 IMDb tt 播放源 / 豆瓣预告片）。 */
    fun loadExternalVideos() {
        val md = readState().metadata ?: return
        val epoch = currentEpoch()
        scope.launch {
            updateState { it.copy(externalVideos = emptyList()) }
            val tt = md.externalIds.imdb
            val list = mutableListOf<ExternalVideoProvider.ExternalVideo>()
            if (tt != null) list += runCatching { externalVideoProvider().imdbPlayback(tt) }.getOrDefault(emptyList())
            if (epoch == currentEpoch() && readState().metadata === md) {
                updateState { it.copy(externalVideos = list) }
            }
        }
    }
}
