package app.cineark.tv.feature.details

import app.cineark.tv.core.data.home.ChartMediaType
import app.cineark.tv.core.data.home.ChartSource
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.metadata.ExternalIds
import app.cineark.tv.feature.metadata.MetadataRepository
import app.cineark.tv.feature.metadata.Ratings
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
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
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.server.resolveSimilarTargetId
import app.cineark.tv.feature.server.resolveSimilarFallbackTypes
import app.cineark.tv.feature.server.matchServerItemForChartWork

internal class DetailsMetadataLoader(
    private val serverRepository: () -> ServerRepository,
    private val metadataRepository: () -> MetadataRepository,
    private val externalVideoProvider: () -> ExternalVideoProvider,
    private val settingsState: () -> AppSettingsStore.Settings,
    private val scope: CoroutineScope,
    private val readAccount: () -> AccountUiState,
    private val readDetails: () -> DetailsUiState,
    private val updateDetails: ((DetailsUiState) -> DetailsUiState) -> Unit,
    private val currentEpoch: () -> Long,
    private val playbackReturn: DetailsSnapshotStack,
    private val onSchedulePrefetch: (MediaServer, LibraryItem) -> Unit,
    private val onSetDetailJob: (Job?) -> Unit,
) {
    /**
     * 加载首页 TMDB / 豆瓣公共榜单条目详情（调用前由门面取消搜索/预取/跨服/详情任务）：
     * 1) 立即展示榜单基础元信息，2) 并发拉取完整 TMDB/豆瓣/维基详情，3) 自动在已配置服务器中匹配可播放条目。
     */
    fun loadChartWork(work: ChartWork) {
        val account = readAccount()
        val active = account.activeServer
        val epoch = currentEpoch()
        playbackReturn.clear()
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
        updateDetails {
            it.copy(
                currentItem = null,
                detailServer = active,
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
                failedVersionServers = emptyList(),
                loading = true,
                error = null,
            )
        }
        val allServers = account.servers
        val st = settingsState()
        val crossServer = st.crossServerSearch && !st.isolatedAccountMode && !account.isolatedAccountMode
        onSetDetailJob(scope.launch {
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
                            val detail = runCatching { repo.itemDetail(srv, matched.id, forPlaybackSetup = true) }.getOrNull() ?: matched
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
                    val favOverride = if (matchedSrv.id != active?.id) fullItem.userDataFavorite else null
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
                    updateDetails {
                        it.copy(
                            currentItem = fullItem,
                            detailServer = matchedSrv,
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
                updateDetails {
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
                    if (epoch == currentEpoch() && readDetails().currentItem == null && readDetails().metadata === md) {
                        updateDetails { it.copy(similarItems = fallbackSimilar) }
                    }
                }
            }
        })
    }

    /** 载入外部视频（优先豆瓣预告片，并发合并 IMDb 播放源）；若快照返回已含外部视频则直接复用，避免清空重拉导致预告片行塌陷错位。 */
    fun loadExternalVideos() {
        val state = readDetails()
        val md = state.metadata
        val item = state.currentItem
        if (md == null && item == null) return
        if (state.externalVideos.isNotEmpty()) return
        val doubanId = item?.doubanId?.takeIf { it.isNotBlank() } ?: md?.externalIds?.douban?.takeIf { it.isNotBlank() }
        val tt = item?.imdbId?.takeIf { it.isNotBlank() } ?: md?.externalIds?.imdb?.takeIf { it.isNotBlank() }
        if (doubanId == null && tt == null) return
        val isTv = item?.type == ItemType.SERIES ||
            item?.type == ItemType.EPISODE ||
            item?.type == ItemType.SEASON ||
            state.seasons.isNotEmpty()
        val epoch = currentEpoch()
        scope.launch {
            val list = coroutineScope {
                val doubanDef = async {
                    if (doubanId != null) {
                        runCatching { externalVideoProvider().doubanTrailers(doubanId, isTv = isTv) }.getOrDefault(emptyList())
                    } else emptyList()
                }
                val imdbDef = async {
                    if (tt != null) {
                        runCatching { externalVideoProvider().imdbPlayback(tt) }.getOrDefault(emptyList())
                    } else emptyList()
                }
                (doubanDef.await() + imdbDef.await()).distinctBy { it.url }
            }
            if (epoch == currentEpoch() && readDetails().currentItem?.id == item?.id && list.isNotEmpty()) {
                updateDetails { it.copy(externalVideos = list) }
            }
        }
    }

}
