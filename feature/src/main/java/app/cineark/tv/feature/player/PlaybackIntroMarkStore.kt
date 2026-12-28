package app.cineark.tv.feature.player

import android.app.Application
import app.cineark.tv.core.player.db.IntroManualMark
import app.cineark.tv.core.player.db.IntroManualMarkDao
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.intro.ChapterIntroParser
import app.cineark.tv.feature.intro.buildIntroMarkScopeKey
import app.cineark.tv.feature.intro.toIntroSegments
import app.cineark.tv.feature.server.IntroLookupRequest
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.state.PlayerSession
import app.cineark.tv.feature.server.resolveDanmakuMeta

internal class PlaybackIntroMarkStore(
    private val serverRepository: () -> ServerRepository,
    private val introManualMarkDao: () -> IntroManualMarkDao,
    private val settingsState: () -> AppSettingsStore.Settings,
    private val scope: CoroutineScope,
    private val readDetails: () -> DetailsUiState,
    private val currentEpoch: () -> Long,
    private val currentEpisodeGen: () -> Long,
    private val activeController: () -> PlayerController?,
    private val activeSession: () -> PlayerSession?,
    private val updateSession: (PlayerSession) -> Unit,
    private val resolveTargetServer: () -> MediaServer?,
) {
    private var introLoadJob: Job? = null
    private var danmakuMetaJob: Job? = null

    fun cancelJobs() {
        introLoadJob?.cancel()
        introLoadJob = null
        danmakuMetaJob?.cancel()
        danmakuMetaJob = null
    }

    fun saveManualIntroMark(
        item: LibraryItem,
        introStartMs: Long? = null,
        introEndMs: Long? = null,
        outroStartMs: Long? = null,
        durationMs: Long,
    ) {
        val server = activeSession()?.server ?: resolveTargetServer()
        val scopeKey = buildIntroMarkScopeKey(server?.id, item)
        val title = item.seriesName?.takeIf { it.isNotBlank() } ?: item.name
        scope.launch {
            val dao = introManualMarkDao()
            val prev = runCatching { dao.get(scopeKey) }.getOrNull()
            val nextIntroStart = introStartMs ?: prev?.introStartMs ?: 0L
            val nextIntroEnd = introEndMs ?: prev?.introEndMs
            val nextOutroStart = outroStartMs ?: prev?.outroStartMs
            val nextOutroOffset = if (outroStartMs != null && durationMs > outroStartMs) {
                (durationMs - outroStartMs).coerceAtLeast(1L)
            } else {
                prev?.outroOffsetFromEndMs
            }
            val updated = IntroManualMark(
                scopeKey = scopeKey,
                title = title,
                introStartMs = nextIntroStart,
                introEndMs = nextIntroEnd,
                outroOffsetFromEndMs = nextOutroOffset,
                outroStartMs = nextOutroStart,
                updatedAt = System.currentTimeMillis(),
            )
            if (server == null) return@launch
            serverRepository().progressSync.writeIfPresent(server.id) { dao.upsert(updated) }
            if (activeSession()?.server?.id == server.id && activeSession()?.item?.id == item.id) {
                activeController()?.applyManualIntroMark(updated, durationMs)
            }
        }
    }

    fun clearManualIntroMark(item: LibraryItem, durationMs: Long) {
        val server = activeSession()?.server ?: resolveTargetServer()
        val scopeKey = buildIntroMarkScopeKey(server?.id, item)
        scope.launch {
            runCatching { introManualMarkDao().delete(scopeKey) }
            val ctrl = activeController() ?: return@launch
            ctrl.applyManualIntroMark(null, durationMs)
            if (server != null) {
                loadIntroForController(server, ctrl, item, durationMs, settingsState().introDataSource)
            }
        }
    }

    fun loadIntroForController(
        server: MediaServer,
        ctrl: PlayerController,
        item: LibraryItem,
        durationMs: Long,
        preferredSource: String,
        expectedEpisodeGen: Long = currentEpisodeGen(),
    ) {
        introLoadJob?.cancel()
        introLoadJob = scope.launch {
            val repo = serverRepository()
            val scopeKey = buildIntroMarkScopeKey(server.id, item)
            val manualMarkDeferred = async {
                runCatching { introManualMarkDao().get(scopeKey) }.getOrNull()
            }
            val serverSegsDeferred = async {
                runCatching { repo.mediaSegments(server, item.id, durationMs) }.getOrDefault(emptyList())
            }
            val seriesDetailDeferred = async {
                if (item.type == ItemType.EPISODE && !item.seriesId.isNullOrBlank()) {
                    val cur = readDetails().currentItem
                    if (cur != null && cur.id == item.seriesId &&
                        (!cur.tvdbId.isNullOrBlank() || !cur.tmdbId.isNullOrBlank() || !cur.imdbId.isNullOrBlank())
                    ) cur else runCatching { repo.itemDetail(server, requireNotNull(item.seriesId)) }.getOrNull()
                } else null
            }

            val manualMark = manualMarkDeferred.await()
            val serverFromApi = serverSegsDeferred.await()
            val seriesDetail = seriesDetailDeferred.await()
            currentCoroutineContext().ensureActive()
            if (expectedEpisodeGen != currentEpisodeGen() ||
                activeController() !== ctrl ||
                activeSession()?.item?.id != item.id ||
                activeSession()?.server?.id != server.id
            ) return@launch

            val markerChapters = ChapterIntroParser.parseServerMarkerChapters(item.chapters, durationMs)
            val keywordChapters = ChapterIntroParser.parseKeywordChapters(item.chapters, durationMs)
            val allGenres = (item.genres + seriesDetail?.genres.orEmpty()).map { it.lowercase() }
            val isAnimeHint = allGenres.any { g ->
                "anime" in g || "animation" in g || "动画" in g || "动漫" in g || "番剧" in g
            }
            val queryTitle = item.seriesName?.takeIf { it.isNotBlank() } ?: seriesDetail?.name?.takeIf { it.isNotBlank() } ?: item.name
            val req = IntroLookupRequest(
                itemId = item.id,
                title = queryTitle,
                seriesId = item.seriesId,
                tvdbId = seriesDetail?.tvdbId?.takeIf { it.isNotBlank() } ?: item.tvdbId,
                tmdbId = seriesDetail?.tmdbId?.takeIf { it.isNotBlank() } ?: item.tmdbId,
                imdbId = seriesDetail?.imdbId?.takeIf { it.isNotBlank() } ?: item.imdbId,
                seasonNumber = item.parentIndexNumber,
                episodeNumber = item.indexNumber,
                durationMs = durationMs,
                isAnimeHint = isAnimeHint,
                preferredSource = preferredSource,
                manualSegments = manualMark?.toIntroSegments(durationMs).orEmpty(),
                serverSegments = serverFromApi + markerChapters,
                chapterSegments = keywordChapters,
            )
            ctrl.loadIntro(req)
        }
    }

    fun loadDanmakuForController(
        server: MediaServer,
        ctrl: PlayerController,
        item: LibraryItem,
        durationMs: Long,
        settings: AppSettingsStore.Settings,
        playbackEpoch: Long,
        initialOriginalTitle: String?,
        initialSeasonName: String?,
        expectedEpisodeGen: Long = currentEpisodeGen(),
    ) {
        danmakuMetaJob?.cancel()
        val ep = item.indexNumber ?: 1
        val queryName = item.seriesName?.takeIf { it.isNotBlank() } ?: item.name
        val isMovie = when (item.type) {
            ItemType.MOVIE -> true
            ItemType.EPISODE -> false
            else -> null
        }
        if (item.type == ItemType.EPISODE && initialOriginalTitle == null && !item.seriesId.isNullOrBlank()) {
            danmakuMetaJob = scope.launch {
                val seriesDetail = runCatching { serverRepository().itemDetail(server, requireNotNull(item.seriesId)) }.getOrNull()
                currentCoroutineContext().ensureActive()
                if (playbackEpoch != currentEpoch() ||
                    expectedEpisodeGen != currentEpisodeGen() ||
                    activeController() !== ctrl ||
                    activeSession()?.item?.id != item.id
                ) return@launch
                val resolvedOrig = seriesDetail?.originalTitle?.takeIf { it.isNotBlank() }
                val resolvedSeason = initialSeasonName
                    ?: resolveDanmakuMeta(item, seriesDetail ?: readDetails().currentItem, readDetails().seasons).second
                if (resolvedOrig != null || resolvedSeason != initialSeasonName) {
                    val cur = activeSession()
                    if (cur != null && cur.item.id == item.id) {
                        updateSession(
                            cur.copy(
                                danmakuOriginalTitle = resolvedOrig ?: cur.danmakuOriginalTitle,
                                danmakuSeasonName = resolvedSeason ?: cur.danmakuSeasonName,
                            ),
                        )
                    }
                }
                if (ctrl.danmakuState != DanmakuLoadState()) return@launch
                ctrl.loadDanmaku(
                    animeName = queryName,
                    episode = ep,
                    durationMs = durationMs,
                    sourceSetting = settings.danmakuSource,
                    customBaseUrl = settings.danmakuCustomUrl,
                    seasonNumber = item.parentIndexNumber,
                    releaseYear = seriesDetail?.year ?: item.year,
                    isMovie = isMovie,
                    originalTitle = resolvedOrig,
                    seasonName = resolvedSeason,
                )
            }
        } else {
            ctrl.loadDanmaku(
                animeName = queryName,
                episode = ep,
                durationMs = durationMs,
                sourceSetting = settings.danmakuSource,
                customBaseUrl = settings.danmakuCustomUrl,
                seasonNumber = item.parentIndexNumber,
                releaseYear = item.year,
                isMovie = isMovie,
                originalTitle = initialOriginalTitle,
                seasonName = initialSeasonName,
            )
        }
    }
}

internal const val IMAGE_CACHE_TRIM_USED_RATIO: Double = 0.60
internal const val IMAGE_CACHE_TRIM_MIN_FREE_BYTES: Long = 96L * 1024L * 1024L
internal const val STARTUP_BACKGROUND_DEFER_MS: Long = 1_500L

/**
 * 接线起播初始弹幕加载：开启自动加载时先延后到首帧/起播窗口后执行；
 * 若用户在 0–1.5s 延后窗口内主动关闭弹幕，则重新挂回按需加载回调，确保后续再次开启弹幕时自动加载。
 */
internal fun armInitialDanmakuLoad(
    ctrl: PlayerController,
    autoEnabled: Boolean,
    scope: CoroutineScope,
    awaitWindow: suspend () -> Boolean,
    load: () -> Unit,
): Job? {
    var scheduledJob: Job? = null
    ctrl.configureInitialDanmaku(autoEnabled) {
        if (autoEnabled) {
            scheduledJob = scope.launch {
                if (!awaitWindow()) return@launch
                if (ctrl.danmakuState != DanmakuLoadState()) return@launch
                if (!ctrl.isDanmakuEnabled()) {
                    ctrl.configureInitialDanmaku(false, load)
                    return@launch
                }
                load()
            }
        } else {
            load()
        }
    }
    return scheduledJob
}

internal fun shouldTrimImageMemoryCacheOnPlaybackStart(
    usedHeapBytes: Long,
    maxHeapBytes: Long,
): Boolean {
    if (maxHeapBytes <= 0L) return false
    val clampedUsed = usedHeapBytes.coerceIn(0L, maxHeapBytes)
    val remaining = maxHeapBytes - clampedUsed
    return remaining < IMAGE_CACHE_TRIM_MIN_FREE_BYTES ||
        clampedUsed.toDouble() / maxHeapBytes.toDouble() >= IMAGE_CACHE_TRIM_USED_RATIO
}

internal fun isJvmHeapPressuredForImageTrim(): Boolean {
    val rt = Runtime.getRuntime()
    val maxHeap = rt.maxMemory()
    val usedHeap = (rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)
    return shouldTrimImageMemoryCacheOnPlaybackStart(usedHeap, maxHeap)
}

internal fun clearCoilMemoryCache(context: Application) {
    runCatching {
        coil3.SingletonImageLoader.get(context).memoryCache?.clear()
    }
}
