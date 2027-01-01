package app.cineark.tv.feature.player

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.exoplayer.ExoPlayer
import app.cineark.tv.core.player.db.IntroManualMark
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.danmaku.DanmakuCandidateAnime
import app.cineark.tv.feature.danmaku.DanmakuCandidateEpisode
import app.cineark.tv.feature.danmaku.DanmakuEpisode
import app.cineark.tv.feature.danmaku.DanmakuRepository
import app.cineark.tv.feature.danmaku.ak.DanmakuConfig
import app.cineark.tv.feature.danmaku.ak.DanmakuContext
import app.cineark.tv.feature.danmaku.ak.DanmakuTimeline
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.IntroLookupRequest
import app.cineark.tv.feature.server.IntroMap
import app.cineark.tv.feature.intro.IntroRepository
import app.cineark.tv.feature.intro.toIntroSegments
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.PlaySource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 弹幕拉取状态与命中条数。 */
@Immutable
data class DanmakuLoadState(
    val loading: Boolean = false,
    val count: Int = 0,
    val query: String = "",
    val message: String? = null,
    val matchedTitle: String? = null,
    val matchedEpisodeTitle: String? = null,
    val sourceLabel: String? = null,
)

internal class PlayerIntroDanmakuController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val danmakuRepo: DanmakuRepository,
    private val introRepo: IntroRepository,
    private val playerProvider: () -> ExoPlayer?,
    private val lastSourceProvider: () -> PlaySource?,
    private val resumeItemIdProvider: () -> String?,
    private val onStartTicker: () -> Unit,
) {
    private val danmakuContext = DanmakuContext(
        DanmakuConfig(fontSize = 42f, scrollSpeed = 226f, speedMultiplier = 1.0f),
    )

    var danmakuState by mutableStateOf(DanmakuLoadState())
    var danmakuOffsetMsState by mutableLongStateOf(0L)
    var danmakuSearchLoading by mutableStateOf(false)
    var danmakuSearchQuery by mutableStateOf("")
    var danmakuSearchError by mutableStateOf<String?>(null)
    var danmakuCandidates by mutableStateOf<List<DanmakuCandidateAnime>>(emptyList())
    var drawOps by mutableStateOf(emptyList<DanmakuContext.DrawOp>())
    var opacity by mutableFloatStateOf(0.85f)
    var introSegments by mutableStateOf<List<IntroSegment>>(emptyList())
    var activeIntroSegment by mutableStateOf<IntroSegment?>(null)
    var danmakuEnabledState by mutableStateOf(true)

    private var danmakuJob: Job? = null
    private var danmakuSearchJob: Job? = null
    private var introJob: Job? = null
    @Volatile
    private var episodeGeneration: Long = 0L

    private var introMap: IntroMap? = null
    private var lastIntroRequest: IntroLookupRequest? = null
    private var lastAssStyleHints: List<IntroSegment> = emptyList()
    private val autoSkippedKeys = mutableSetOf<String>()
    private var initialDanmakuLoad: (() -> Unit)? = null
    private var skipIntroEnabled = true
    private var skipOutroEnabled = false
    private var canvasWidth = 1920
    private var canvasHeight = 1080
    private var danmakuPositionMs = 0L

    val hasActiveDanmaku: Boolean get() = danmakuEnabledState && danmakuContext.hasDanmaku
    val hasIntroSegments: Boolean get() = introMap?.segments?.isNotEmpty() == true
    val currentDanmakuConfig: DanmakuConfig get() = danmakuContext.config

    fun advanceGeneration() {
        episodeGeneration += 1L
        introJob?.cancel()
        introJob = null
    }

    fun resetForNextEpisode() {
        advanceGeneration()
        activeIntroSegment = null
        introMap = null
        introSegments = emptyList()
        lastIntroRequest = null
        lastAssStyleHints = emptyList()
        autoSkippedKeys.clear()
        initialDanmakuLoad = null
        danmakuJob?.cancel()
        danmakuSearchJob?.cancel()
        danmakuContext.clear()
        drawOps = emptyList()
        danmakuState = DanmakuLoadState()
        danmakuOffsetMsState = 0L
        danmakuSearchLoading = false
        danmakuSearchQuery = ""
        danmakuSearchError = null
        danmakuCandidates = emptyList()
    }

    fun resetActiveIntro() {
        activeIntroSegment = null
    }

    fun setCanvasSize(w: Int, h: Int) {
        if (w > 0) canvasWidth = w
        if (h > 0) canvasHeight = h
    }

    fun applyUserPrefs(skipIntro: Boolean, skipOutro: Boolean, danmakuOpacity: Float) {
        skipIntroEnabled = skipIntro
        skipOutroEnabled = skipOutro
        opacity = danmakuOpacity.coerceIn(0f, 1f)
    }

    fun isSkipIntroEnabled(): Boolean = skipIntroEnabled
    fun isSkipOutroEnabled(): Boolean = skipOutroEnabled
    fun isDanmakuEnabled(): Boolean = danmakuEnabledState

    fun applyDanmakuStyle(
        opacity: Float,
        fontSizeLabel: String,
        speedLabel: String,
        areaLabel: String = "全屏",
        blockTop: Boolean? = null,
        blockBottom: Boolean? = null,
        blockColor: Boolean? = null,
        densityLabel: String? = null,
    ) {
        val cur = danmakuContext.config
        val resolvedBlockTop = blockTop ?: cur.blockTop
        val resolvedBlockBottom = blockBottom ?: cur.blockBottom
        val resolvedBlockColor = blockColor ?: cur.blockColor
        val fontSizePx = when (fontSizeLabel) {
            "小" -> 34f
            "大" -> 52f
            else -> 42f
        }
        val speedMultiplier = when (speedLabel) {
            "0.75×", "慢" -> 0.75f
            "1.25×", "快" -> 1.25f
            "1.5×" -> 1.50f
            else -> 1.0f
        }
        val speedPx = 226f * speedMultiplier
        val maxLanes = when (areaLabel) {
            "1/4 屏" -> 3
            "半屏" -> 5
            "3/4 屏" -> 8
            else -> 11
        }
        val (gapMult, maxCount) = when (densityLabel) {
            "清爽" -> 1.85f to 18
            "不限" -> 0.75f to 0
            "标准" -> 1.0f to 42
            else -> danmakuContext.config.gapMultiplier to danmakuContext.config.maxScreenCount
        }
        this.opacity = opacity.coerceIn(0.1f, 1f)
        val nextCfg = danmakuContext.config.copy(
            fontSize = fontSizePx,
            scrollSpeed = speedPx,
            speedMultiplier = speedMultiplier,
            maxLanes = maxLanes,
            blockTop = resolvedBlockTop,
            blockBottom = resolvedBlockBottom,
            blockColor = resolvedBlockColor,
            gapMultiplier = gapMult,
            maxScreenCount = maxCount,
        )
        if (danmakuContext.config != nextCfg) {
            danmakuContext.config = nextCfg
            danmakuContext.requestResync()
            renderDanmaku()
        }
    }

    fun loadIntro(request: IntroLookupRequest) {
        introJob?.cancel()
        lastIntroRequest = request
        autoSkippedKeys.clear()
        val gen = episodeGeneration
        val withAss = if (request.assSegments.isEmpty() && lastAssStyleHints.isNotEmpty()) {
            request.copy(assSegments = lastAssStyleHints)
        } else request
        introJob = scope.launch {
            val map = try {
                introRepo.build(withAss)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
            if (gen != episodeGeneration || lastIntroRequest?.itemId != request.itemId) return@launch
            if (map != null) {
                val merged = if (lastAssStyleHints.isNotEmpty()) {
                    IntroRepository.mergeIntroSegments(map.segments + lastAssStyleHints)
                } else map.segments
                introMap = map.copy(segments = merged, autoSkip = merged.any { it.confidence >= 0.7f })
                introSegments = merged
            }
        }
    }

    fun mergeAssStyleIntroSegments(segments: List<IntroSegment>) {
        if (segments.isEmpty()) return
        lastAssStyleHints = segments
        val req = lastIntroRequest
        val chapterAllowed = req?.preferredSource == null ||
            req.preferredSource.split(',', '，')
                .mapNotNull(IntroRepository::normalizeSourceKey)
                .any { it == "chapter" }
        if (!chapterAllowed) return
        val base = introMap?.segments.orEmpty()
        val merged = IntroRepository.mergeIntroSegments(base + segments)
        introMap = IntroMap(
            itemId = req?.itemId ?: resumeItemIdProvider().orEmpty(),
            segments = merged,
            autoSkip = merged.any { it.confidence >= 0.7f },
        )
        introSegments = merged
    }

    fun applyManualIntroMark(mark: IntroManualMark?, durationMs: Long) {
        autoSkippedKeys.clear()
        val manualSegs = mark?.toIntroSegments(durationMs).orEmpty()
        val prev = introMap?.segments.orEmpty().filterNot { it.source.equals("manual", true) }
        val merged = IntroRepository.mergeIntroSegments(manualSegs + prev)
        introMap = IntroMap(
            itemId = lastIntroRequest?.itemId ?: resumeItemIdProvider().orEmpty(),
            segments = merged,
            autoSkip = merged.any { it.confidence >= 0.7f },
        )
        introSegments = merged
    }

    fun onFrame(positionMs: Long, deltaMs: Long, width: Int = canvasWidth, height: Int = canvasHeight) {
        danmakuPositionMs = positionMs
        renderDanmaku(positionMs, deltaMs, width, height)
        val im = introMap
        val inSeg = im?.segments?.firstOrNull { seg ->
            positionMs >= seg.startMs && positionMs < seg.endMs
        }
        if (activeIntroSegment != inSeg) {
            activeIntroSegment = inSeg
        }
        if (im != null && inSeg != null && im.autoSkip &&
            ((inSeg.kind == IntroKind.OP && skipIntroEnabled) || (inSeg.kind == IntroKind.ED && skipOutroEnabled))
        ) {
            val key = "${inSeg.kind}:${inSeg.startMs}:${inSeg.endMs}"
            if (autoSkippedKeys.add(key)) {
                playerProvider()?.seekTo(inSeg.endMs)
            }
        }
    }

    fun tickFrame(positionMs: Long, deltaMs: Long) {
        onFrame(positionMs, deltaMs, canvasWidth, canvasHeight)
    }

    private fun renderDanmaku(
        positionMs: Long = playerProvider()?.currentPosition?.coerceAtLeast(0L) ?: danmakuPositionMs,
        deltaMs: Long = 0L,
        width: Int = canvasWidth,
        height: Int = canvasHeight,
    ) {
        if (!danmakuEnabledState || !danmakuContext.hasDanmaku || positionMs < danmakuOffsetMsState) {
            if (drawOps.isNotEmpty()) drawOps = emptyList()
            return
        }
        val effectivePosMs = computeDanmakuEffectivePositionMs(positionMs, danmakuOffsetMsState)
        danmakuContext.update(effectivePosMs, deltaMs, width, height)
        drawOps = danmakuContext.pendingDrawOps
    }

    private fun replaceDanmaku(timeline: DanmakuTimeline) {
        danmakuContext.replace(timeline)
        renderDanmaku()
        if (playerProvider() != null && danmakuContext.hasDanmaku) onStartTicker()
    }

    fun loadDanmaku(
        animeName: String,
        episode: Int,
        durationMs: Long,
        sourceSetting: String = AppSettingsStore.DEFAULT_DANMAKU_SOURCES,
        customBaseUrl: String = "",
        localDanmakuUrls: List<String> = emptyList(),
        streamUrl: String? = lastSourceProvider()?.streamUrl,
        itemId: String? = resumeItemIdProvider(),
        seasonNumber: Int? = null,
        forceRefresh: Boolean = false,
        releaseYear: Int? = null,
        isMovie: Boolean? = null,
        originalTitle: String? = null,
        seasonName: String? = null,
    ) {
        val q = animeName.trim()
        initialDanmakuLoad = null
        if (forceRefresh) setDanmakuEnabled(true)
        danmakuJob?.cancel()
        if (q.isBlank()) {
            replaceDanmaku(DanmakuTimeline(emptyList()))
            danmakuState = DanmakuLoadState(loading = false, count = 0, query = "", message = "缺少剧名")
            return
        }
        val sidecarUrls = localDanmakuUrls.ifEmpty {
            lastSourceProvider()?.externalSubtitles.orEmpty().filter(::isExternalDanmakuTrack).map { it.url }
        }
        val localDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "danmaku")
        danmakuState = DanmakuLoadState(
            loading = true,
            count = danmakuState.count,
            query = q,
            message = "搜索「$q」弹幕…",
        )
        val gen = episodeGeneration
        danmakuJob = scope.launch {
            val (ep, timeline) = withContext(Dispatchers.Default) {
                val loaded = try {
                    danmakuRepo.fetchForTitle(
                        keyword = q,
                        episode = episode,
                        durationMs = durationMs,
                        sourceSetting = sourceSetting,
                        customBaseUrl = customBaseUrl,
                        localDanmakuUrls = sidecarUrls,
                        streamUrl = streamUrl,
                        localDanmakuDir = localDir,
                        itemId = itemId,
                        seasonNumber = seasonNumber,
                        forceRefresh = forceRefresh,
                        releaseYear = releaseYear,
                        isMovie = isMovie,
                        originalTitle = originalTitle,
                        seasonName = seasonName,
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    PlayerDiagnosticLogger.w(PlayerDiagnosticLogger.TAG_PLAYER, "Danmaku load failed", t)
                    DanmakuEpisode("", episode, emptyList())
                }
                loaded to DanmakuTimeline(loaded.items)
            }
            if (gen != episodeGeneration) return@launch
            replaceDanmaku(timeline)
            if (timeline.items.isNotEmpty()) {
                val detailSuffix = listOfNotNull(
                    ep.sourceLabel?.takeIf { it.isNotBlank() },
                    ep.matchedTitle?.takeIf { it.isNotBlank() && !it.equals(q, ignoreCase = true) },
                ).joinToString(" · ")
                danmakuState = DanmakuLoadState(
                    loading = false,
                    count = timeline.items.size,
                    query = q,
                    message = if (detailSuffix.isNotEmpty()) {
                        "已加载 ${timeline.items.size} 条弹幕（$detailSuffix）"
                    } else {
                        "已加载 ${timeline.items.size} 条弹幕"
                    },
                    matchedTitle = ep.matchedTitle,
                    matchedEpisodeTitle = ep.matchedEpisodeTitle,
                    sourceLabel = ep.sourceLabel,
                )
            } else {
                danmakuState = DanmakuLoadState(
                    loading = false,
                    count = 0,
                    query = q,
                    message = ep.statusMessage ?: "未命中「$q」第 $episode 集弹幕",
                )
            }
        }
    }

    fun setDanmakuOffsetMs(offsetMs: Long) {
        val clamped = clampDanmakuOffsetMs(offsetMs)
        if (clamped == danmakuOffsetMsState) return
        danmakuOffsetMsState = clamped
        danmakuContext.requestResync()
        renderDanmaku()
    }

    fun adjustDanmakuOffsetMs(deltaMs: Long) {
        setDanmakuOffsetMs(danmakuOffsetMsState + deltaMs)
    }

    fun searchDanmakuCandidates(
        keyword: String,
        sourceSetting: String = AppSettingsStore.DEFAULT_DANMAKU_SOURCES,
        customBaseUrl: String = "",
        episodeHint: Int = 1,
    ) {
        val q = keyword.trim()
        danmakuSearchJob?.cancel()
        danmakuSearchQuery = q
        if (q.isEmpty()) {
            danmakuSearchLoading = false
            danmakuCandidates = emptyList()
            danmakuSearchError = "请输入片名关键词"
            return
        }
        danmakuSearchLoading = true
        danmakuSearchError = null
        danmakuSearchJob = scope.launch {
            val list = withContext(Dispatchers.Default) {
                try {
                    danmakuRepo.searchCandidates(
                        keyword = q,
                        sourceSetting = sourceSetting,
                        customBaseUrl = customBaseUrl,
                        episodeHint = episodeHint,
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    PlayerDiagnosticLogger.w(PlayerDiagnosticLogger.TAG_PLAYER, "Manual danmaku search failed", t)
                    emptyList()
                }
            }
            danmakuCandidates = list
            danmakuSearchLoading = false
            val enabledSources = AppSettingsStore.parseDanmakuSources(sourceSetting)
            val useDandan = enabledSources.isEmpty() || enabledSources.any { it == "弹弹play" }
            val useCustom = enabledSources.any { it == "自定义" } &&
                customBaseUrl.trim().startsWith("http", ignoreCase = true)
            danmakuSearchError = when {
                list.isNotEmpty() -> null
                useDandan && !useCustom && !danmakuRepo.hasDandanCredentials() ->
                    "弹弹play 官方源需在设置中填写 AppId/Secret，或启用自定义弹幕源"
                else -> "未找到与「$q」相关的弹幕作品"
            }
        }
    }

    fun selectDanmakuCandidateEpisode(
        candidate: DanmakuCandidateAnime,
        episode: DanmakuCandidateEpisode,
        durationMs: Long,
    ) {
        initialDanmakuLoad = null
        danmakuJob?.cancel()
        danmakuContext.clear()
        drawOps = emptyList()
        danmakuOffsetMsState = 0L
        danmakuEnabledState = true
        danmakuState = DanmakuLoadState(
            loading = true,
            query = candidate.animeTitle,
            message = "加载「${candidate.animeTitle} · ${episode.episodeTitle}」…",
        )
        val gen = episodeGeneration
        danmakuJob = scope.launch {
            val timeline = withContext(Dispatchers.Default) {
                val loaded = try {
                    danmakuRepo.fetchCandidateEpisode(
                        candidate = candidate,
                        episode = episode,
                        durationMs = durationMs,
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    PlayerDiagnosticLogger.w(PlayerDiagnosticLogger.TAG_PLAYER, "Manual danmaku fetch failed", t)
                    DanmakuEpisode(candidate.animeId, episode.episodeNumber ?: 1, emptyList())
                }
                DanmakuTimeline(loaded.items)
            }
            if (gen != episodeGeneration) return@launch
            replaceDanmaku(timeline)
            if (timeline.items.isNotEmpty()) {
                danmakuState = DanmakuLoadState(
                    loading = false,
                    count = timeline.items.size,
                    query = candidate.animeTitle,
                    message = "已加载 ${timeline.items.size} 条弹幕（${candidate.sourceLabel} · ${candidate.animeTitle}）",
                    matchedTitle = candidate.animeTitle,
                    matchedEpisodeTitle = episode.episodeTitle,
                    sourceLabel = candidate.sourceLabel,
                )
            } else {
                danmakuState = DanmakuLoadState(
                    loading = false,
                    count = 0,
                    query = candidate.animeTitle,
                    message = "「${candidate.animeTitle} · ${episode.episodeTitle}」暂无弹幕",
                    matchedTitle = candidate.animeTitle,
                    matchedEpisodeTitle = episode.episodeTitle,
                    sourceLabel = candidate.sourceLabel,
                )
            }
        }
    }

    fun configureInitialDanmaku(enabled: Boolean, load: () -> Unit) {
        initialDanmakuLoad = load
        setDanmakuEnabled(enabled)
    }

    fun setDanmakuEnabled(enabled: Boolean) {
        danmakuEnabledState = enabled
        if (!enabled) {
            drawOps = emptyList()
        } else {
            val load = initialDanmakuLoad
            initialDanmakuLoad = null
            load?.invoke()
            renderDanmaku()
            if (playerProvider() != null) onStartTicker()
        }
    }

    fun release() {
        advanceGeneration()
        initialDanmakuLoad = null
        danmakuSearchJob?.cancel()
        danmakuJob?.cancel()
        drawOps = emptyList()
        introSegments = emptyList()
        activeIntroSegment = null
        danmakuContext.clear()
    }
}
