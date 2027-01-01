package app.cineark.tv.feature.home

import app.cineark.tv.core.data.cache.BoundedLruMap
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.metadata.MetadataRepository
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal class HeroTrailerCoordinator(
    private val serverRepository: () -> ServerRepository,
    private val metadataRepository: () -> MetadataRepository,
    private val externalVideoProvider: () -> ExternalVideoProvider,
    private val settingsState: () -> AppSettingsStore.Settings,
    private val scope: CoroutineScope,
    private val readHeroItems: () -> List<LibraryItem>,
    private val readActiveServer: () -> MediaServer?,
    private val currentEpoch: () -> Long,
    private val clockMs: () -> Long,
    private val autoPlayHeroTrailerProvider: () -> Boolean = { true },
) {
    private data class CachedTrailer(val urls: List<String>, val storedAtMs: Long)

    private val _heroMetadata = MutableStateFlow<AggregatedMetadata?>(null)
    val heroMetadata: StateFlow<AggregatedMetadata?> = _heroMetadata.asStateFlow()

    private val _heroMetadataItemId = MutableStateFlow<String?>(null)
    val heroMetadataItemId: StateFlow<String?> = _heroMetadataItemId.asStateFlow()

    private val _heroTrailerUrl = MutableStateFlow<String?>(null)
    val heroTrailerUrl: StateFlow<String?> = _heroTrailerUrl.asStateFlow()

    private val _heroTrailerUrls = MutableStateFlow<List<String>>(emptyList())
    val heroTrailerUrls: StateFlow<List<String>> = _heroTrailerUrls.asStateFlow()

    private var heroFocusJob: Job? = null
    @Volatile
    private var currentHeroFocusId: String? = null
    @Volatile
    private var lastFetchTrailers: Boolean = true
    private val trailerLock = Any()
    private val activeTrailerCandidates = mutableListOf<String>()
    private val failedTrailerUrls = mutableSetOf<String>()
    private val heroMetaCache = BoundedLruMap<String, AggregatedMetadata>(100)
    private val heroTrailerCache = BoundedLruMap<String, CachedTrailer>(64)

    fun clearPresentation() {
        _heroMetadata.value = null
        _heroMetadataItemId.value = null
        _heroTrailerUrl.value = null
        _heroTrailerUrls.value = emptyList()
    }

    fun clearTrailerUrl() {
        _heroTrailerUrl.value = null
        _heroTrailerUrls.value = emptyList()
    }

    fun cancelFocusJob() {
        heroFocusJob?.cancel()
    }

    fun onRatingSourcesChanged() {
        heroMetaCache.clear()
        val curHeroId = currentHeroFocusId
        val heroItems = readHeroItems()
        val curHero = heroItems.firstOrNull { it.id == curHeroId }
            ?: heroItems.firstOrNull()
        if (!settingsState().hideHomeRecommendations && curHero != null) {
            onHeroItemFocused(curHero, forceRefresh = true, fetchTrailers = autoPlayHeroTrailerProvider())
        }
    }

    fun onAccountSwitched() {
        heroFocusJob?.cancel()
        synchronized(trailerLock) {
            currentHeroFocusId = null
            activeTrailerCandidates.clear()
            failedTrailerUrls.clear()
        }
        clearPresentation()
        heroMetaCache.clear()
        heroTrailerCache.clear()
    }

    fun clearMemoryCaches() {
        heroMetaCache.clear()
        heroTrailerCache.clear()
    }

    /**
     * Hero 缩略图焦点切换：防抖 700ms 后自动拉取 IMDb/TMDB 评分聚合信息，
     * 并解析本地预告片 / RemoteTrailers / 豆瓣 / IMDb 直链宣传片用于背景自动静默播发。
     * - 同一条目已在加载或已有可用预告片时直接幂等返回，避免重复触发。
     * - 本地/直链预告片与已知外部 ID 预告片无需等待慢速评分聚合；豆瓣与 IMDb 并发解析、先到先播，
     *   避免国内/海外任一网络慢或超时拖死另一条可用直链。
     */
    fun onHeroItemFocused(
        item: LibraryItem,
        forceRefresh: Boolean = false,
        fetchTrailers: Boolean = autoPlayHeroTrailerProvider(),
    ) {
        if (settingsState().hideHomeRecommendations) return
        val sameItem = currentHeroFocusId == item.id
        val metaSatisfied = heroMetaCache[item.id] != null && _heroMetadataItemId.value == item.id
        val trailerSatisfied = !fetchTrailers || !_heroTrailerUrl.value.isNullOrBlank()
        if (!forceRefresh && sameItem && lastFetchTrailers == fetchTrailers &&
            (heroFocusJob?.isActive == true || (metaSatisfied && trailerSatisfied))
        ) {
            return
        }
        heroFocusJob?.cancel()
        lastFetchTrailers = fetchTrailers
        val cachedMeta = heroMetaCache[item.id]
        val now = clockMs()
        val cachedTrailerEntry = if (fetchTrailers) heroTrailerCache[item.id] else null
        val trailerTtl = if (!cachedTrailerEntry?.urls.isNullOrEmpty()) {
            CachePolicy.TRAILER_MEMORY_TTL_MS
        } else {
            CachePolicy.TRAILER_MISS_MEMORY_TTL_MS
        }
        val hasFreshTrailerCache = if (!fetchTrailers) {
            true
        } else {
            cachedTrailerEntry != null && (now - cachedTrailerEntry.storedAtMs) in 0L until trailerTtl
        }
        val cachedUrls = if (fetchTrailers && hasFreshTrailerCache) cachedTrailerEntry?.urls.orEmpty() else emptyList()
        if (fetchTrailers && cachedTrailerEntry != null && !hasFreshTrailerCache) {
            heroTrailerCache.remove(item.id)
        }
        synchronized(trailerLock) {
            currentHeroFocusId = item.id
            activeTrailerCandidates.clear()
            activeTrailerCandidates.addAll(cachedUrls)
            failedTrailerUrls.clear()
        }
        _heroMetadata.value = cachedMeta
        _heroMetadataItemId.value = if (cachedMeta != null) item.id else null
        _heroTrailerUrls.value = cachedUrls
        _heroTrailerUrl.value = cachedUrls.firstOrNull()
        if (cachedMeta != null && hasFreshTrailerCache) return
        val server = readActiveServer()
        val epoch = currentEpoch()
        heroFocusJob = scope.launch {
            delay(700)
            if (epoch != currentEpoch() || currentHeroFocusId != item.id) return@launch
            val queryName = item.seriesName?.takeIf { it.isNotBlank() } ?: item.name
            val isTv = item.type == ItemType.SERIES || item.type == ItemType.EPISODE || item.type == ItemType.SEASON
            val enabledSources = AppSettingsStore.parseRatingSources(settingsState().ratingSources)

            coroutineScope {
                val mdDef = async {
                    cachedMeta ?: try {
                        metadataRepository().fetchForItem(
                            title = queryName,
                            year = item.year,
                            isTv = isTv,
                            imdbId = item.imdbId,
                            tmdbId = item.tmdbId?.toLongOrNull(),
                            doubanId = item.doubanId,
                            genres = item.genres,
                            enabledRatingSources = enabledSources,
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Exception) {
                        null
                    }
                }
                val metaPublishJob = launch {
                    val md = mdDef.await()
                    ensureActive()
                    if (epoch != currentEpoch()) return@launch
                    if (md != null) heroMetaCache[item.id] = md
                    if (currentHeroFocusId == item.id && md != null) {
                        _heroMetadata.value = md
                        _heroMetadataItemId.value = item.id
                    }
                }

                if (!fetchTrailers || hasFreshTrailerCache) {
                    metaPublishJob.join()
                    return@coroutineScope
                }

                // 1) 先拉不依赖外部评分聚合的直链/服务端本地预告片，命中即刻开播并继续收集多条。
                val collectedUrls = LinkedHashSet<String>()
                var hadSourceFailure = false
                val (fastUrls, fastFailed) = resolveDirectAndLocalTrailers(server, item) { url ->
                    if (collectedUrls.size < MAX_TRAILER_CANDIDATES && collectedUrls.add(url)) {
                        publishTrailerCandidate(epoch, item.id, url)
                    }
                }
                if (fastFailed) hadSourceFailure = true
                for (u in fastUrls) {
                    if (collectedUrls.size >= MAX_TRAILER_CANDIDATES) break
                    if (collectedUrls.add(u)) {
                        publishTrailerCandidate(epoch, item.id, u)
                    }
                }

                // 2) 若本地/直链未命中，并发解析豆瓣与 IMDb 多条预告片：
                //    - 已知 item.doubanId / item.imdbId 时立即开查，不阻塞在慢速多源评分；
                //    - 豆瓣就绪立刻开播并追加其余预告片，IMDb 若先就绪则最多等待豆瓣 400ms 后立刻开播，互不拖死。
                if (collectedUrls.isEmpty()) {
                    val doubanDef = async {
                        val dbId = item.doubanId?.takeIf { it.isNotBlank() }
                            ?: mdDef.await()?.externalIds?.douban?.takeIf { it.isNotBlank() }
                            ?: return@async (emptyList<String>() to false)
                        val (videos, failed) = try {
                            externalVideoProvider().doubanTrailersWithStatus(dbId, isTv = isTv)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Exception) {
                            emptyList<ExternalVideoProvider.ExternalVideo>() to true
                        }
                        val playable = videos
                            .mapNotNull { it.url.takeIf(::isPlayableDirectUrl) }
                            .distinct()
                            .take(MAX_TRAILER_CANDIDATES)
                        for (u in playable) publishTrailerCandidate(epoch, item.id, u)
                        playable to failed
                    }
                    val imdbDef = async {
                        val ttId = item.imdbId?.takeIf { it.isNotBlank() }
                            ?: mdDef.await()?.externalIds?.imdb?.takeIf { it.isNotBlank() }
                            ?: return@async (emptyList<String>() to false)
                        val (videos, failed) = try {
                            externalVideoProvider().imdbPlaybackWithStatus(ttId)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Exception) {
                            emptyList<ExternalVideoProvider.ExternalVideo>() to true
                        }
                        val playable = videos
                            .mapNotNull { it.url.takeIf(::isPlayableDirectUrl) }
                            .distinct()
                            .take(MAX_TRAILER_CANDIDATES)
                        if (playable.isNotEmpty()) {
                            // 给快速响应的豆瓣短暂优先窗口，避免并发竞态；若豆瓣慢/超时则立即播 IMDb。
                            if (doubanDef.isActive) {
                                withTimeoutOrNull(400L) { doubanDef.await() }
                            }
                            for (u in playable) publishTrailerCandidate(epoch, item.id, u)
                        }
                        playable to failed
                    }
                    val (dbUrls, dbFailed) = doubanDef.await()
                    val (imdbUrls, imdbFailed) = imdbDef.await()
                    if (dbFailed || imdbFailed) hadSourceFailure = true
                    for (u in dbUrls) {
                        if (collectedUrls.size >= MAX_TRAILER_CANDIDATES) break
                        collectedUrls += u
                    }
                    for (u in imdbUrls) {
                        if (collectedUrls.size >= MAX_TRAILER_CANDIDATES) break
                        collectedUrls += u
                    }
                }

                metaPublishJob.join()
                ensureActive()
                synchronized(trailerLock) {
                    if (epoch != currentEpoch() || currentHeroFocusId != item.id) return@synchronized
                    val finalList = collectedUrls.filterNot { it in failedTrailerUrls }
                    val allowCacheMiss = failedTrailerUrls.isEmpty() && !hadSourceFailure
                    if (finalList.isNotEmpty() || allowCacheMiss) {
                        heroTrailerCache[item.id] = CachedTrailer(finalList, clockMs())
                    }
                }
            }
        }
    }


    private fun publishTrailerCandidate(epoch: Long, itemId: String, url: String) {
        if (url.isBlank()) return
        synchronized(trailerLock) {
            if (epoch != currentEpoch() || currentHeroFocusId != itemId || url in failedTrailerUrls) return
            if (url !in activeTrailerCandidates && activeTrailerCandidates.size < MAX_TRAILER_CANDIDATES) {
                activeTrailerCandidates.add(url)
            }
            val live = activeTrailerCandidates.filterNot { it in failedTrailerUrls }
            _heroTrailerUrls.value = live
            _heroTrailerUrl.value = live.firstOrNull()
        }
    }


    /** 当前 Hero 预告片队列中某条播放失败时，将其剔除并继续顺播其余候选。 */
    fun onHeroTrailerPlaybackError(failedUrl: String) {
        if (failedUrl.isBlank()) return
        synchronized(trailerLock) {
            if (failedUrl !in activeTrailerCandidates && _heroTrailerUrl.value != failedUrl) return
            failedTrailerUrls.add(failedUrl)
            currentHeroFocusId?.let { id ->
                heroTrailerCache[id]?.let { cached ->
                    val remaining = cached.urls.filterNot { it in failedTrailerUrls }
                    if (remaining.isEmpty()) heroTrailerCache.remove(id)
                    else heroTrailerCache[id] = cached.copy(urls = remaining)
                }
            }
            val live = activeTrailerCandidates.filterNot { it in failedTrailerUrls }
            _heroTrailerUrls.value = live
            _heroTrailerUrl.value = live.firstOrNull()
        }
    }


    private suspend fun resolveDirectAndLocalTrailers(
        server: MediaServer?,
        item: LibraryItem,
        onUrlFound: (String) -> Unit = {},
    ): Pair<List<String>, Boolean> {
        val urls = LinkedHashSet<String>()
        var hadFailure = false
        item.remoteTrailerUrl?.takeIf { isPlayableDirectUrl(it) }?.let {
            if (urls.add(it)) onUrlFound(it)
        }
        if (server != null) {
            val repo = serverRepository()
            val local = try {
                repo.localTrailers(server, item.id)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                hadFailure = true
                emptyList()
            }
            val localCap = if (urls.isNotEmpty()) MAX_LOCAL_TRAILERS_WITH_REMOTE else MAX_LOCAL_TRAILERS
            for (entry in local.take(localCap)) {
                if (urls.size >= MAX_TRAILER_CANDIDATES) break
                val src = try {
                    repo.playSource(server, entry.id, forPlaybackSetup = false)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    hadFailure = true
                    null
                }
                src?.streamUrl?.takeIf { it.isNotBlank() }?.let {
                    if (urls.add(it)) onUrlFound(it)
                }
            }
        }
        return urls.toList() to hadFailure
    }


    private fun isPlayableDirectUrl(url: String): Boolean {
        val lower = url.lowercase()
        if ("youtube.com" in lower || "youtu.be" in lower || "bilibili.com" in lower) return false
        return lower.startsWith("http://") || lower.startsWith("https://")
    }

    private companion object {
        const val MAX_TRAILER_CANDIDATES = 5
        const val MAX_LOCAL_TRAILERS = 3
        const val MAX_LOCAL_TRAILERS_WITH_REMOTE = 2
    }

}
