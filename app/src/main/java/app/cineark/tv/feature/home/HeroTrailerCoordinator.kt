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
) {
    private data class CachedTrailer(val urls: List<String>, val storedAtMs: Long)

    private val _heroMetadata = MutableStateFlow<AggregatedMetadata?>(null)
    val heroMetadata: StateFlow<AggregatedMetadata?> = _heroMetadata.asStateFlow()

    private val _heroTrailerUrl = MutableStateFlow<String?>(null)
    val heroTrailerUrl: StateFlow<String?> = _heroTrailerUrl.asStateFlow()

    private var heroFocusJob: Job? = null
    @Volatile
    private var currentHeroFocusId: String? = null
    private val trailerLock = Any()
    private val activeTrailerCandidates = mutableListOf<String>()
    private val failedTrailerUrls = mutableSetOf<String>()
    private var activeTrailerIndex: Int = 0
    private val heroMetaCache = BoundedLruMap<String, AggregatedMetadata>(100)
    private val heroTrailerCache = BoundedLruMap<String, CachedTrailer>(64)

    fun clearPresentation() {
        _heroMetadata.value = null
        _heroTrailerUrl.value = null
    }

    fun clearTrailerUrl() {
        _heroTrailerUrl.value = null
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
            onHeroItemFocused(curHero, forceRefresh = true)
        }
    }

    fun onAccountSwitched() {
        heroFocusJob?.cancel()
        synchronized(trailerLock) {
            currentHeroFocusId = null
            activeTrailerCandidates.clear()
            failedTrailerUrls.clear()
            activeTrailerIndex = 0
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
    fun onHeroItemFocused(item: LibraryItem, forceRefresh: Boolean = false) {
        if (settingsState().hideHomeRecommendations) return
        if (!forceRefresh && currentHeroFocusId == item.id &&
            (heroFocusJob?.isActive == true || !_heroTrailerUrl.value.isNullOrBlank())
        ) {
            return
        }
        heroFocusJob?.cancel()
        val cachedMeta = heroMetaCache[item.id]
        val now = clockMs()
        val cachedTrailerEntry = heroTrailerCache[item.id]
        val trailerTtl = if (!cachedTrailerEntry?.urls.isNullOrEmpty()) {
            CachePolicy.TRAILER_MEMORY_TTL_MS
        } else {
            CachePolicy.TRAILER_MISS_MEMORY_TTL_MS
        }
        val hasFreshTrailerCache = cachedTrailerEntry != null && (now - cachedTrailerEntry.storedAtMs) in 0L until trailerTtl
        val cachedUrls = if (hasFreshTrailerCache) cachedTrailerEntry?.urls.orEmpty() else emptyList()
        if (cachedTrailerEntry != null && !hasFreshTrailerCache) {
            heroTrailerCache.remove(item.id)
        }
        synchronized(trailerLock) {
            currentHeroFocusId = item.id
            activeTrailerCandidates.clear()
            activeTrailerCandidates.addAll(cachedUrls)
            failedTrailerUrls.clear()
            activeTrailerIndex = 0
        }
        _heroMetadata.value = cachedMeta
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
                    }
                }

                if (hasFreshTrailerCache) {
                    metaPublishJob.join()
                    return@coroutineScope
                }

                // 1) 先拉不依赖外部评分聚合的直链/服务端本地预告片，命中即刻开播。
                val collectedUrls = LinkedHashSet<String>()
                var hadSourceFailure = false
                val (fastUrls, fastFailed) = resolveDirectAndLocalTrailers(server, item)
                if (fastFailed) hadSourceFailure = true
                for (u in fastUrls) {
                    if (collectedUrls.add(u)) {
                        publishTrailerCandidate(epoch, item.id, u)
                    }
                }

                // 2) 若本地/直链未命中，并发解析豆瓣与 IMDb 预告片：
                //    - 已知 item.doubanId / item.imdbId 时立即开查，不阻塞在慢速多源评分；
                //    - 豆瓣就绪立刻开播，IMDb 若先就绪则最多等待豆瓣 400ms 后立刻开播，互不拖死。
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
                        val playable = videos.mapNotNull { it.url.takeIf(::isPlayableDirectUrl) }.distinct()
                        playable.firstOrNull()?.let { publishTrailerCandidate(epoch, item.id, it) }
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
                        val playable = videos.mapNotNull { it.url.takeIf(::isPlayableDirectUrl) }.distinct()
                        val firstImdb = playable.firstOrNull()
                        if (firstImdb != null) {
                            // 给快速响应的豆瓣短暂优先窗口，避免并发竞态；若豆瓣慢/超时则立即播 IMDb。
                            if (doubanDef.isActive) {
                                withTimeoutOrNull(400L) { doubanDef.await() }
                            }
                            publishTrailerCandidate(epoch, item.id, firstImdb)
                        }
                        playable to failed
                    }
                    val (dbUrls, dbFailed) = doubanDef.await()
                    val (imdbUrls, imdbFailed) = imdbDef.await()
                    if (dbFailed || imdbFailed) hadSourceFailure = true
                    dbUrls.firstOrNull()?.let { collectedUrls += it }
                    imdbUrls.firstOrNull()?.let { collectedUrls += it }
                }

                metaPublishJob.join()
                ensureActive()
                if (epoch != currentEpoch() || currentHeroFocusId != item.id) return@coroutineScope
                val finalList = collectedUrls.toList()
                if (finalList.isNotEmpty() || !hadSourceFailure) {
                    heroTrailerCache[item.id] = CachedTrailer(finalList, clockMs())
                }
            }
        }
    }


    private fun publishTrailerCandidate(epoch: Long, itemId: String, url: String) {
        if (url.isBlank()) return
        synchronized(trailerLock) {
            if (epoch != currentEpoch() || currentHeroFocusId != itemId) return
            if (url !in activeTrailerCandidates) {
                activeTrailerCandidates.add(url)
            }
            if (_heroTrailerUrl.value.isNullOrBlank() && url !in failedTrailerUrls) {
                activeTrailerIndex = activeTrailerCandidates.indexOf(url).coerceAtLeast(0)
                _heroTrailerUrl.value = url
            }
        }
    }


    /** 当前 Hero 预告片播放失败时，自动切换到下一条可用候选地址（如豆瓣失败切 IMDb）。 */
    fun onHeroTrailerPlaybackError(failedUrl: String) {
        if (failedUrl.isBlank()) return
        synchronized(trailerLock) {
            if (_heroTrailerUrl.value != failedUrl) return
            failedTrailerUrls.add(failedUrl)
            var nextIdx = activeTrailerIndex + 1
            while (nextIdx in activeTrailerCandidates.indices && activeTrailerCandidates[nextIdx] in failedTrailerUrls) {
                nextIdx++
            }
            if (nextIdx in activeTrailerCandidates.indices) {
                activeTrailerIndex = nextIdx
                _heroTrailerUrl.value = activeTrailerCandidates[nextIdx]
            } else {
                activeTrailerIndex = activeTrailerCandidates.size
                _heroTrailerUrl.value = null
            }
        }
    }


    private suspend fun resolveDirectAndLocalTrailers(
        server: MediaServer?,
        item: LibraryItem,
    ): Pair<List<String>, Boolean> {
        val urls = mutableListOf<String>()
        var hadFailure = false
        item.remoteTrailerUrl?.takeIf { isPlayableDirectUrl(it) }?.let { urls += it }
        if (server != null && urls.isEmpty()) {
            val repo = serverRepository()
            val local = try {
                repo.localTrailers(server, item.id)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                hadFailure = true
                emptyList()
            }
            val firstLocal = local.firstOrNull()
            if (firstLocal != null) {
                val src = try {
                    repo.playSource(server, firstLocal.id, forPlaybackSetup = false)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    hadFailure = true
                    null
                }
                src?.streamUrl?.takeIf { it.isNotBlank() }?.let { urls += it }
            }
        }
        return urls.distinct() to hadFailure
    }


    private fun isPlayableDirectUrl(url: String): Boolean {
        val lower = url.lowercase()
        if ("youtube.com" in lower || "youtu.be" in lower || "bilibili.com" in lower) return false
        return lower.startsWith("http://") || lower.startsWith("https://")
    }


}
