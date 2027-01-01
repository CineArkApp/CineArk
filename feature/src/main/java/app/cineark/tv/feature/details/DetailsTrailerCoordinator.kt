package app.cineark.tv.feature.details

import app.cineark.tv.core.data.cache.BoundedLruMap
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import app.cineark.tv.feature.state.DetailsUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 详情页停留背景预告片协调器（TV 端专用）：
 * - 按优先级解析直链预告片 -> 已加载外部视频 -> 服务端 LocalTrailers（外围低优，不污染起播冷却）-> 豆瓣/IMDb 并发直链；
 * - 命中首条可用直链即刻发布，播放失败自动回退到下一条候选；
 * - 切条目、退页、进播放页或切账号时立即取消并清空状态。
 */
internal class DetailsTrailerCoordinator(
    private val serverRepository: () -> ServerRepository,
    private val externalVideoProvider: () -> ExternalVideoProvider,
    private val scope: CoroutineScope,
    private val readDetails: () -> DetailsUiState,
    private val detailServer: () -> MediaServer?,
    private val currentEpoch: () -> Long,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private data class Lookup(
        val contentId: String,
        val remote: String?,
        val doubanId: String?,
        val imdbId: String?,
        val externalUrls: List<String>,
    )

    private data class CachedTrailer(
        val urls: List<String>,
        val lookupSig: Lookup,
        val storedAtMs: Long,
    )

    private val _detailsTrailerUrl = MutableStateFlow<String?>(null)
    val detailsTrailerUrl: StateFlow<String?> = _detailsTrailerUrl.asStateFlow()

    private val _detailsTrailerUrls = MutableStateFlow<List<String>>(emptyList())
    val detailsTrailerUrls: StateFlow<List<String>> = _detailsTrailerUrls.asStateFlow()

    private var resolveJob: Job? = null
    private val trailerLock = Any()
    @Volatile
    private var activeContentId: String? = null
    @Volatile
    private var activeLookupSig: Lookup? = null
    private val activeCandidates = mutableListOf<String>()
    private val failedUrls = mutableSetOf<String>()
    private val trailerCache = BoundedLruMap<String, CachedTrailer>(64)

    fun cancelAndClear() {
        resolveJob?.cancel()
        resolveJob = null
        synchronized(trailerLock) {
            activeContentId = null
            activeLookupSig = null
            activeCandidates.clear()
            failedUrls.clear()
        }
        _detailsTrailerUrl.value = null
        _detailsTrailerUrls.value = emptyList()
    }

    fun onAccountSwitched() {
        cancelAndClear()
        trailerCache.clear()
    }

    fun clearCache() {
        trailerCache.clear()
    }

    fun requestTrailer() {
        val state = readDetails()
        val item = state.currentItem
        val md = state.metadata
        val server = detailServer()
        val contentId = resolveContentId(server, item, md) ?: return
        val doubanId = item?.doubanId?.takeIf { it.isNotBlank() }
            ?: md?.externalIds?.douban?.takeIf { it.isNotBlank() }
        val imdbId = item?.imdbId?.takeIf { it.isNotBlank() }
            ?: md?.externalIds?.imdb?.takeIf { it.isNotBlank() }
        val externalDirectUrls = state.externalVideos
            .mapNotNull { it.url.takeIf(::isPlayableDirectUrl) }
            .distinct()
        val lookupSig = Lookup(contentId, item?.remoteTrailerUrl, doubanId, imdbId, externalDirectUrls)
        val excluded = synchronized(trailerLock) {
            if (activeLookupSig == lookupSig &&
                (!_detailsTrailerUrl.value.isNullOrBlank() || resolveJob?.isActive == true)
            ) return

            resolveJob?.cancel()
            if (activeContentId != contentId) failedUrls.clear()
            activeContentId = contentId
            activeLookupSig = lookupSig
            activeCandidates.clear()
            _detailsTrailerUrl.value = null
            _detailsTrailerUrls.value = emptyList()

            val cached = trailerCache[contentId]
            if (cached != null) {
                val ttl = if (cached.urls.isEmpty()) CachePolicy.TRAILER_MISS_MEMORY_TTL_MS
                    else CachePolicy.TRAILER_MEMORY_TTL_MS
                if (cached.lookupSig == lookupSig && clockMs() - cached.storedAtMs in 0L until ttl) {
                    val live = cached.urls.filterNot { it in failedUrls }
                    activeCandidates.addAll(live)
                    _detailsTrailerUrls.value = live
                    _detailsTrailerUrl.value = live.firstOrNull()
                    if (activeCandidates.isNotEmpty() || cached.urls.isEmpty()) return
                }
                trailerCache.remove(contentId)
            }
            failedUrls.toSet()
        }

        val epoch = currentEpoch()
        val isTv = item?.type == ItemType.SERIES ||
            item?.type == ItemType.EPISODE ||
            item?.type == ItemType.SEASON ||
            state.seasons.isNotEmpty()

        resolveJob = scope.launch {
            if (epoch != currentEpoch() || activeLookupSig !== lookupSig) return@launch
            coroutineScope {
                val collected = LinkedHashSet<String>()
                var hadSourceFailure = false

                // 1) 直链 / 已拉取外部视频 / 服务端 LocalTrailers（无需等待慢速外部接口，支持多条收集）
                val (fastUrls, fastFailed) = resolveFastTrailers(server, item, externalDirectUrls, excluded) { url ->
                    if (url !in excluded && collected.size < MAX_TRAILER_CANDIDATES && collected.add(url)) {
                        publishCandidate(epoch, lookupSig, url)
                    }
                }
                if (fastFailed) hadSourceFailure = true
                for (u in fastUrls) {
                    if (collected.size >= MAX_TRAILER_CANDIDATES) break
                    if (u !in excluded && collected.add(u)) publishCandidate(epoch, lookupSig, u)
                }

                // 2) 未命中时并发查豆瓣与 IMDb 多条直链（豆瓣 400ms 优先窗口）
                if (collected.isEmpty() && (doubanId != null || imdbId != null)) {
                    val doubanDef = async {
                        if (doubanId == null) return@async (emptyList<String>() to false)
                        val (videos, failed) = try {
                            externalVideoProvider().doubanTrailersWithStatus(doubanId, isTv = isTv)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Exception) {
                            emptyList<ExternalVideoProvider.ExternalVideo>() to true
                        }
                        val playable = videos
                            .map { it.url }
                            .filter { it !in excluded && isPlayableDirectUrl(it) }
                            .distinct()
                            .take(MAX_TRAILER_CANDIDATES)
                        for (u in playable) publishCandidate(epoch, lookupSig, u)
                        playable to failed
                    }
                    val imdbDef = async {
                        if (imdbId == null) return@async (emptyList<String>() to false)
                        val (videos, failed) = try {
                            externalVideoProvider().imdbPlaybackWithStatus(imdbId)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Exception) {
                            emptyList<ExternalVideoProvider.ExternalVideo>() to true
                        }
                        val playable = videos
                            .map { it.url }
                            .filter { it !in excluded && isPlayableDirectUrl(it) }
                            .distinct()
                            .take(MAX_TRAILER_CANDIDATES)
                        if (playable.isNotEmpty()) {
                            if (doubanDef.isActive) {
                                withTimeoutOrNull(400L) { doubanDef.await() }
                            }
                            for (u in playable) publishCandidate(epoch, lookupSig, u)
                        }
                        playable to failed
                    }
                    val (dbUrls, dbFailed) = doubanDef.await()
                    val (imdbUrls, imdbFailed) = imdbDef.await()
                    if (dbFailed || imdbFailed) hadSourceFailure = true
                    for (u in dbUrls) {
                        if (collected.size >= MAX_TRAILER_CANDIDATES) break
                        collected += u
                    }
                    for (u in imdbUrls) {
                        if (collected.size >= MAX_TRAILER_CANDIDATES) break
                        collected += u
                    }
                }

                ensureActive()
                synchronized(trailerLock) {
                    // 对比请求实例，防止 A → B → A 时第一次解析的迟到结果重新写回。
                    if (epoch != currentEpoch() || activeLookupSig !== lookupSig) return@synchronized
                    val finalList = collected.filterNot { it in failedUrls }
                    val allowCacheMiss = failedUrls.isEmpty() && !hadSourceFailure &&
                        (doubanId != null || imdbId != null || md != null)
                    if (finalList.isNotEmpty() || allowCacheMiss) {
                        trailerCache[contentId] = CachedTrailer(finalList, lookupSig, clockMs())
                    }
                }
            }
        }
    }

    fun onPlaybackError(failedUrl: String) {
        if (failedUrl.isBlank()) return
        synchronized(trailerLock) {
            if (failedUrl !in activeCandidates && _detailsTrailerUrl.value != failedUrl) return
            failedUrls.add(failedUrl)
            activeContentId?.let { id ->
                trailerCache[id]?.let { cached ->
                    val remaining = cached.urls.filterNot { it in failedUrls }
                    if (remaining.isEmpty()) trailerCache.remove(id)
                    else trailerCache[id] = cached.copy(urls = remaining)
                }
            }
            val live = activeCandidates.filterNot { it in failedUrls }
            _detailsTrailerUrls.value = live
            _detailsTrailerUrl.value = live.firstOrNull()
        }
    }

    private fun publishCandidate(epoch: Long, lookup: Lookup, url: String) {
        if (url.isBlank()) return
        synchronized(trailerLock) {
            if (epoch != currentEpoch() || activeLookupSig !== lookup || url in failedUrls) return
            if (url !in activeCandidates && activeCandidates.size < MAX_TRAILER_CANDIDATES) {
                activeCandidates.add(url)
            }
            val live = activeCandidates.filterNot { it in failedUrls }
            _detailsTrailerUrls.value = live
            _detailsTrailerUrl.value = live.firstOrNull()
        }
    }

    private suspend fun resolveFastTrailers(
        server: MediaServer?,
        item: LibraryItem?,
        externalDirectUrls: List<String>,
        excluded: Set<String>,
        onUrlFound: (String) -> Unit = {},
    ): Pair<List<String>, Boolean> {
        val urls = LinkedHashSet<String>()
        var hadFailure = false
        item?.remoteTrailerUrl?.takeIf { it !in excluded && isPlayableDirectUrl(it) }?.let {
            if (urls.add(it)) onUrlFound(it)
        }
        if (server != null && item != null) {
            val targetId = if (item.type == ItemType.EPISODE && !item.seriesId.isNullOrBlank()) {
                item.seriesId ?: item.id
            } else {
                item.id
            }
            val repo = serverRepository()
            val local = try {
                repo.localTrailers(server, targetId)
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
                src?.streamUrl?.takeIf { it.isNotBlank() && it !in excluded }?.let {
                    if (urls.add(it)) onUrlFound(it)
                }
            }
        }
        for (ext in externalDirectUrls) {
            if (urls.size >= MAX_TRAILER_CANDIDATES) break
            if (ext !in excluded && urls.add(ext)) onUrlFound(ext)
        }
        return urls.toList() to hadFailure
    }

    private fun resolveContentId(
        server: MediaServer?,
        item: LibraryItem?,
        md: AggregatedMetadata?,
    ): String? {
        if (item != null) {
            val coreId = if (item.type == ItemType.EPISODE && !item.seriesId.isNullOrBlank()) item.seriesId else item.id
            return "${server?.id.orEmpty()}|item:$coreId"
        }
        val extKey = md?.externalIds?.imdb?.takeIf { it.isNotBlank() }
            ?: md?.externalIds?.douban?.takeIf { it.isNotBlank() }
            ?: md?.externalIds?.tmdb?.takeIf { it.isNotBlank() }
            ?: md?.title?.takeIf { it.isNotBlank() }
            ?: return null
        return "meta:$extKey"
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
