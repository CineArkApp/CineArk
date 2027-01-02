package app.cineark.tv.feature.details

import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.player.db.PlaybackPositionDao
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.feature.metadata.MetadataRepository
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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.state.PersonDetailsState
import app.cineark.tv.feature.state.PersonalShelfUiState
import app.cineark.tv.feature.metadata.isWikipediaDisambiguation
import app.cineark.tv.feature.server.mergeLibraryItemPreservingExisting
import app.cineark.tv.feature.server.resolveSimilarTargetId
import app.cineark.tv.feature.server.resolveSimilarFallbackTypes
import app.cineark.tv.feature.server.mergeCastMembers
import app.cineark.tv.feature.server.mergeLocalPlaybackProgress

/**
 * 详情页与演职员页协调入口：维护详情、演职员任务与详情所属服务器，
 * 负责任务取消顺序、详情/人物/搜索命中/榜单/外部视频加载及子组件接线；
 * 导航快照栈、季集加载与用户操作分别由 `DetailsSnapshotStack`、`DetailsEpisodeLoader` 与 `DetailsActionHandler` 独占维护。
 * 跨领域任务取消顺序（搜索/跨服/预取）继续由 `MainViewModel` 门面编排。
 */
internal class DetailsNavigationCoordinator(
    private val serverRepository: () -> ServerRepository,
    private val metadataRepository: () -> MetadataRepository,
    private val playbackPositionDao: () -> PlaybackPositionDao,
    private val externalVideoProvider: () -> ExternalVideoProvider,
    private val settingsState: () -> AppSettingsStore.Settings,
    private val scope: CoroutineScope,
    private val readAccount: () -> AccountUiState,
    private val readDetails: () -> DetailsUiState,
    private val readPersonal: () -> PersonalShelfUiState,
    private val readResumeItems: () -> List<LibraryItem>,
    private val updateDetails: ((DetailsUiState) -> DetailsUiState) -> Unit,
    private val applyFavoriteLocally: (serverId: String, item: LibraryItem, nextFav: Boolean, sameDetailServer: Boolean, isActiveServer: Boolean) -> Unit,
    private val applyPlayedLocally: (serverId: String, item: LibraryItem, nextPlayed: Boolean, isSeries: Boolean, sameDetailServer: Boolean, sameSeries: Boolean) -> Unit,
    private val applyResumeRemovedLocally: (serverId: String, item: LibraryItem, isActiveServer: Boolean, rollback: Boolean, restoreInResume: Boolean, restoreInHistory: Boolean) -> Unit,
    private val currentEpoch: () -> Long,
    private val currentSessionItemSeriesId: () -> String?,
    private val onLoadFavorites: () -> Unit,
    private val onRefreshServerFavorites: (String) -> Unit = {},
    private val onRefreshResumeFromServer: suspend (MediaServer) -> Unit,
    private val onSchedulePrefetch: (MediaServer, LibraryItem) -> Unit,
) {
    private var detailJob: Job? = null
    private var mediaRefreshJob: Job? = null
    private var personJob: Job? = null
    private val playbackReturn = DetailsSnapshotStack()
    private val snapshotStack = DetailsSnapshotStack()
    private val trailerCoordinator = DetailsTrailerCoordinator(
        serverRepository = serverRepository,
        externalVideoProvider = externalVideoProvider,
        scope = scope,
        readDetails = readDetails,
        detailServer = ::detailServer,
        currentEpoch = currentEpoch,
    )
    val detailsTrailerUrl: StateFlow<String?> get() = trailerCoordinator.detailsTrailerUrl
    val detailsTrailerUrls: StateFlow<List<String>> get() = trailerCoordinator.detailsTrailerUrls
    private val episodeLoader = DetailsEpisodeLoader(
        serverRepository = serverRepository,
        playbackPositionDao = playbackPositionDao,
        scope = scope,
        readDetails = readDetails,
        updateDetails = updateDetails,
        currentEpoch = currentEpoch,
        detailServer = ::detailServer,
        currentSessionItemSeriesId = currentSessionItemSeriesId,
    )
    private val actionHandler = DetailsActionHandler(
        serverRepository = serverRepository,
        playbackPositionDao = playbackPositionDao,
        scope = scope,
        readAccount = readAccount,
        readDetails = readDetails,
        readPersonal = readPersonal,
        readResumeItems = readResumeItems,
        updateDetails = updateDetails,
        applyFavoriteLocally = applyFavoriteLocally,
        applyPlayedLocally = applyPlayedLocally,
        applyResumeRemovedLocally = applyResumeRemovedLocally,
        currentEpoch = currentEpoch,
        detailServer = ::detailServer,
        onLoadFavorites = onLoadFavorites,
        onRefreshServerFavorites = onRefreshServerFavorites,
        onRefreshResumeFromServer = onRefreshResumeFromServer,
        onReloadSelectedSeason = episodeLoader::reloadSelectedSeason,
    )

    fun detailServer(): MediaServer? = readDetails().detailServer ?: readAccount().activeServer

    /** 其他版本使用独立的季集上下文，退出播放时不消耗详情页的导航栈。 */
    fun beginCandidatePlayback(server: MediaServer, item: LibraryItem) {
        cancelPendingDetailLoad()
        val previous = readDetails()
        prepareItem(server, item)
        playbackReturn.pushDetail(previous, previous.detailServer)
    }

    fun finishCandidatePlayback() {
        val previous = playbackReturn.popDetail() ?: return
        cancelPendingDetailLoad()
        updateDetails { DetailsSnapshotStack.restoreDetailState(it, previous) }
    }

    fun onAccountSwitched() {
        trailerCoordinator.onAccountSwitched()
        clearNavigationSnapshots()
        updateDetails { it.copy(detailServer = null) }
    }

    /** 移除非当前账号时，清理指向该账号的详情/演职员状态与快照栈，避免残留隐私数据。 */
    fun onServerRemoved(serverId: String) {
        snapshotStack.removeServerSnapshots(serverId)
        playbackReturn.removeServerSnapshots(serverId)
        updateDetails { cur ->
            cur.copy(itemFavoriteOverrides = cur.itemFavoriteOverrides.filterKeys { it.first != serverId })
        }
        if (readDetails().detailServer?.id == serverId) {
            cancelPendingDetailLoad()
            updateDetails { cur ->
                cur.copy(
                    detailServer = null,
                    currentItem = null,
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
                    crossServerVersions = cur.crossServerVersions.filterNot { it.server.id == serverId },
                    crossServerSearching = false,
                    crossServerServerCount = 0,
                    failedVersionServers = emptyList(),
                    loading = false,
                )
            }
        }
        if (readDetails().personDetails?.server?.id == serverId) {
            personJob?.cancel()
            updateDetails { cur ->
                if (cur.personDetails?.server?.id == serverId) cur.copy(personDetails = null) else cur
            }
        }
    }

    /** 压入当前详情页快照（从详情跳转相似影片/演员作品前调用）。 */
    fun pushDetailSnapshot() {
        val state = readDetails()
        snapshotStack.pushDetail(state, state.detailServer)
    }

    /** 弹出并恢复上一级详情页快照；栈空返回 false。 */
    fun popDetailSnapshot(): Boolean {
        cancelPendingDetailLoad()
        val snap = snapshotStack.popDetail() ?: return false
        playbackReturn.clear()
        updateDetails { DetailsSnapshotStack.restoreDetailState(it, snap) }
        return true
    }

    /** 压入当前演职员页快照（避免二级人物跳转丢失上级状态）。 */
    fun pushPersonSnapshot() {
        snapshotStack.pushPerson(readDetails())
    }

    /** 弹出并恢复上一级演职员页快照；栈空返回 false。 */
    fun popPersonSnapshot(): Boolean {
        personJob?.cancel()
        val snap = snapshotStack.popPerson() ?: return false
        updateDetails { DetailsSnapshotStack.restorePersonState(it, snap) }
        return true
    }

    /** 清空详情与演职员快照栈（resetTo / 切换账号时调用）。 */
    fun clearNavigationSnapshots() {
        cancelPendingDetailLoad()
        personJob?.cancel()
        snapshotStack.clear()
        playbackReturn.clear()
    }

    /** 取消进行中的详情加载任务（从详情返回上一页时防旧请求回写覆盖，同时复位 loading 防止泄漏到其他页面）。 */
    fun cancelPendingDetailLoad() {
        val hadActive = detailJob?.isActive == true
        detailJob?.cancel()
        mediaRefreshJob?.cancel()
        trailerCoordinator.cancelAndClear()
        episodeLoader.cancelEpisodes()
        if (hadActive) {
            updateDetails { it.copy(loading = false) }
        }
    }

    /** 起播前取消在途详情页元数据/相似片任务（避免晚到后触发 schedulePrefetch），保留已加载的分集抽屉上下文。 */
    fun cancelDetailMetadataLoadForPlayback() {
        val hadActive = detailJob?.isActive == true
        detailJob?.cancel()
        mediaRefreshJob?.cancel()
        trailerCoordinator.cancelAndClear()
        if (hadActive) {
            updateDetails { it.copy(loading = false) }
        }
    }

    /** 退出播放返回详情页时，若当前可播条目缺少片源规格（如之前因瞬态网络异常漏拉），按前景高优路径静默补拉一次。 */
    fun refreshCurrentItemDetailIfMediaMissing() {
        if (detailJob?.isActive == true || mediaRefreshJob?.isActive == true) return
        val cur = readDetails().currentItem ?: return
        if (cur.type == ItemType.SERIES || cur.type == ItemType.SEASON) return
        if (cur.mediaVersions.isNotEmpty()) return
        val server = detailServer() ?: return
        val epoch = currentEpoch()
        val targetId = cur.id
        mediaRefreshJob = scope.launch {
            val fresh = runCatching { serverRepository().itemDetail(server, targetId, forPlaybackSetup = true) }.getOrNull()
                ?: return@launch
            if (epoch != currentEpoch()) return@launch
            updateDetails { state ->
                val latest = state.currentItem
                if (latest != null && latest.id == targetId && latest.mediaVersions.isEmpty() && fresh.mediaVersions.isNotEmpty()) {
                    state.copy(currentItem = mergeLibraryItemPreservingExisting(latest, fresh))
                } else {
                    state
                }
            }
        }
    }

    /** 消费已展示的详情页一次性提示，防止切入其它剧集详情页时重复弹出。 */
    fun consumeDetailsNotice(tick: Int) = actionHandler.consumeDetailsNotice(tick)

    /** 收藏/取消收藏当前条目（详情页 ♡ 按钮）；成功后刷新收藏列表。 */
    fun toggleFavorite(onResult: (Boolean) -> Unit = {}) = actionHandler.toggleFavorite(onResult)

    /** 收藏/取消收藏任意条目（单集默认提升为所属整部剧集）；同步服务器并刷新状态。 */
    fun toggleItemFavorite(
        item: LibraryItem,
        targetServer: MediaServer? = null,
        onResult: (Boolean) -> Unit = {},
    ) = actionHandler.toggleItemFavorite(item, targetServer = targetServer, onResult = onResult)

    /** 详情页：载入剧集的季列表（series 类型条目）并默认选第一季。 */
    fun loadSeasons(seriesId: String) = episodeLoader.loadSeasons(seriesId)

    /** 详情页/播放页抽屉：切换季并载入该季集列表。 */
    fun selectSeason(seasonId: String) = episodeLoader.selectSeason(seasonId)

    /** 详情页手机端单击分集卡/网格：同步预览集与片源规格。 */
    fun previewEpisode(ep: LibraryItem) = episodeLoader.previewEpisode(ep)

    /** 详情页和深链共用目标切换，避免将上一个条目的季集或版本带入新播放。 */
    fun prepareItem(server: MediaServer?, item: LibraryItem) {
        mediaRefreshJob?.cancel()
        trailerCoordinator.cancelAndClear()
        playbackReturn.clear()
        updateDetails {
            it.copy(
                detailServer = server,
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
                failedVersionServers = emptyList(),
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
        val server = targetServer ?: readAccount().activeServer
        val epoch = currentEpoch()
        prepareItem(server, item)
        detailJob = scope.launch {
            val repo = serverRepository()
            val metaRepo = metadataRepository()
            val isRemoteServer = fromCrossServer && server != null && server.id != readAccount().activeServer?.id
            coroutineScope {
                val detailDef = async {
                    if (server != null) runCatching { repo.itemDetail(server, item.id, forPlaybackSetup = true) }.getOrNull() else null
                }
                val initialSimilarTargetId = resolveSimilarTargetId(item)
                val initialSimilarDef = async {
                    if (server != null) {
                        runCatching { repo.similarItems(server, initialSimilarTargetId, 12) }
                            .getOrNull()
                    } else emptyList()
                }
                // 先等待单条详情补齐 ProviderIds/评分/类型（绝不让 null 覆盖原有的 communityRating 等字段）。
                val fullItem = detailDef.await()
                // 直接复用单条详情里的 UserData.IsFavorite，避免额外拉取 100 条收藏列表。
                val favOverride = if (isRemoteServer) {
                    fullItem?.userDataFavorite ?: item.userDataFavorite
                } else null
                val mergedSelf = if (fullItem != null) mergeLibraryItemPreservingExisting(item, fullItem) else item
                val seriesDetail = if (server != null && mergedSelf.type == ItemType.EPISODE && !mergedSelf.seriesId.isNullOrBlank()) {
                    runCatching { repo.itemDetail(server, requireNotNull(mergedSelf.seriesId), forPlaybackSetup = true) }.getOrNull()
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
                if (readDetails().currentItem?.id == item.id) {
                    updateDetails { it.copy(currentItem = finalWithLocal) }
                    // 详情主数据落地后即刻启动媒体预取（PlaybackInfo + 256 KiB 首段），不等待慢速外部评分抓取（豆瓣/IMDb/TMDB）。
                    if (settingsState().mediaPrefetch && server != null) {
                        onSchedulePrefetch(server, finalItem)
                    }
                }
                if (server != null && finalItem.type == ItemType.EPISODE) {
                    launch { ensureEpisodesLoadedForEpisode(server, finalItem) }
                }
                // 相似推荐独立异步落地：单集改用 seriesId，空结果按同类型/全库兜底，不被慢速外部元数据请求阻塞。
                if (server != null) {
                    launch recommendations@{
                        val targetId = resolveSimilarTargetId(finalItem)
                        val excludeIds = setOfNotNull(finalItem.id, finalItem.seriesId, item.id)
                        val directHits = if (targetId == initialSimilarTargetId) {
                            initialSimilarDef.await() ?: return@recommendations
                        } else {
                            initialSimilarDef.cancel()
                            runCatching { repo.similarItems(server, targetId, 12) }
                                .getOrNull() ?: return@recommendations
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
                        if (epoch == currentEpoch() && readDetails().currentItem?.id == item.id) {
                            updateDetails { it.copy(similarItems = similar) }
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
                        title = if (finalItem.type == ItemType.EPISODE && !finalItem.seriesName.isNullOrBlank()) finalItem.seriesName.orEmpty() else finalItem.name,
                        year = finalItem.year,
                        overview = finalItem.overview,
                        cast = serverCast,
                    )
                    else -> null
                }
                if (readDetails().currentItem?.id == item.id) {
                    updateDetails {
                        it.copy(
                            currentItemFavoriteOverride = favOverride,
                            metadata = md,
                            loading = false,
                            error = if (md == null && fullItem == null) "未匹配到元数据" else null,
                        )
                    }
                }
            }
        }
    }

    /** 标记/取消已看当前条目（详情页 ✓ 按钮）；同步服务器并刷新续播列表。 */
    fun togglePlayed(onResult: (Boolean) -> Unit = {}) = actionHandler.togglePlayed(onResult)

    /** 标记/取消已看任意条目（详情页主体或选集长按菜单）；同步更新剧集列表与续播状态。 */
    fun toggleItemPlayed(
        item: LibraryItem,
        targetServer: MediaServer? = null,
        onResult: (Boolean) -> Unit = {},
    ) = actionHandler.toggleItemPlayed(item, targetServer = targetServer, onResult = onResult)

    /** 打开演职员详情页：优先按 serverPersonId/名字查询服务器作品（电影/剧集 + 单集），并用 TMDB 人物信息补全简介与代表作。 */
    fun openPerson(member: CastMember) {
        val server = detailServer()
        val epoch = currentEpoch()
        personJob?.cancel()
        updateDetails {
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
                updateDetails {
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
    fun removeFromResume(item: LibraryItem, server: MediaServer) = actionHandler.removeFromResume(item, server)

    /** 单集直达播放或打开详情时自动补拉同季选集列表，确保选集抽屉与自动连播可用。 */
    suspend fun ensureEpisodesLoadedForEpisode(server: MediaServer, ep: LibraryItem) =
        episodeLoader.ensureEpisodesLoadedForEpisode(server, ep)

    /** 播放上报落定后刷新当前详情页选集列表，确保分集已看/续播进度与服务器一致。 */
    suspend fun refreshSeriesEpisodesAfterPlayback(server: MediaServer, item: LibraryItem) =
        episodeLoader.refreshSeriesEpisodesAfterPlayback(server, item)

    /** 从搜索命中加载聚合元数据（调用前由门面取消搜索/详情/预取任务）。 */
    fun loadSearchHit(hit: TmdbProvider.SearchHit) {
        val epoch = currentEpoch()
        playbackReturn.clear()
        // 搜索结果无服务器流：同步清 currentItem 与跨服/分集残留，避免旧任务或旧状态串入新条目。
        updateDetails {
            it.copy(
                metadata = null,
                detailServer = readAccount().activeServer,
                currentItem = null,
                currentItemFavoriteOverride = null,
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
                failedVersionServers = emptyList(),
                loading = true,
                error = null,
            )
        }
        detailJob = scope.launch {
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
                    val active = readAccount().activeServer
                    updateDetails {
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
                        if (epoch == currentEpoch() && readDetails().currentItem == null && readDetails().metadata === md) {
                            updateDetails { it.copy(similarItems = sim) }
                        }
                    }
                }
                .onFailure { e ->
                    ensureActive()
                    if (epoch == currentEpoch()) {
                        updateDetails { it.copy(loading = false, error = e.message) }
                    }
                }
        }
    }

    private val metadataLoader = DetailsMetadataLoader(
        serverRepository = serverRepository,
        metadataRepository = metadataRepository,
        externalVideoProvider = externalVideoProvider,
        settingsState = settingsState,
        scope = scope,
        readAccount = readAccount,
        readDetails = readDetails,
        updateDetails = updateDetails,
        currentEpoch = currentEpoch,
        playbackReturn = playbackReturn,
        onSchedulePrefetch = onSchedulePrefetch,
        onSetDetailJob = { detailJob = it },
    )

    fun loadChartWork(work: ChartWork) = metadataLoader.loadChartWork(work)

    fun loadExternalVideos() = metadataLoader.loadExternalVideos()

    fun requestDetailsTrailer() = trailerCoordinator.requestTrailer()

    fun onDetailsTrailerPlaybackError(failedUrl: String) = trailerCoordinator.onPlaybackError(failedUrl)

    fun clearDetailsTrailerCache() = trailerCoordinator.clearCache()
}
