package app.cineark.tv.feature.player

import androidx.media3.ui.AspectRatioFrameLayout
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.intro.IntroKind
import app.cineark.tv.feature.intro.IntroSegment
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaVersion

/** 进度条片头/片尾高亮区间（归一化比例 0f..1f）。 */
internal data class SegmentMarkerRange(
    val kind: IntroKind,
    val startFrac: Float,
    val endFrac: Float,
)

internal fun computeSegmentMarkerRanges(
    segments: List<IntroSegment>,
    durationMs: Long,
): List<SegmentMarkerRange> {
    if (durationMs <= 0L || segments.isEmpty()) return emptyList()
    return segments.mapNotNull { seg ->
        if (seg.endMs <= seg.startMs || seg.startMs >= durationMs) return@mapNotNull null
        val start = (seg.startMs.toFloat() / durationMs).coerceIn(0f, 1f)
        val end = (seg.endMs.toFloat() / durationMs).coerceIn(start, 1f)
        if (end <= start) null else SegmentMarkerRange(seg.kind, start, end)
    }
}

/** 播放页画面比例模式。 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
enum class PlayerAspectMode(
    val label: String,
    val shortLabel: String,
    val resizeMode: Int,
) {
    FIT("适应屏幕", "适应", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    ZOOM("填满裁切", "填满", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
    FILL("拉伸铺满", "拉伸", AspectRatioFrameLayout.RESIZE_MODE_FILL),
    ;

    fun next(): PlayerAspectMode = entries[(ordinal + 1) % entries.size]
}

/** 格式化播放页主标题（单集显示「剧名 · S1:E58 集名」，电影显示片名）。 */
internal fun formatPlayerDisplayTitle(item: LibraryItem): String {
    if (item.type == ItemType.EPISODE) {
        val se = buildString {
            item.parentIndexNumber?.let { append("S$it:") }
            item.indexNumber?.let { append("E$it") }
        }
        val epPart = listOf(se, item.name.trim()).filter { it.isNotBlank() }.joinToString(" ")
        val series = item.seriesName?.trim().orEmpty()
        return when {
            series.isNotBlank() && epPart.isNotBlank() -> "$series · $epPart"
            series.isNotBlank() -> series
            epPart.isNotBlank() -> epPart
            else -> "正在播放"
        }
    }
    return item.name.ifBlank { "正在播放" }
}


/** 播放页返回键分层动作（确保子面板先退回父面板，不越级退出播放器）。 */
internal enum class PlayerBackAction {
    BLOCKED_BY_LOCK,
    POP_PANEL_SUB,
    CLOSE_PANEL,
    CLOSE_EPISODES,
    CLOSE_INFO_HUD,
    CANCEL_SEEK_PREVIEW,
    HIDE_OSD,
    DISMISS_SKIP_PROMPT,
    EXIT_PLAYER,
}

internal fun resolvePlayerBackAction(
    hasPanelSub: Boolean,
    hasPanel: Boolean,
    episodeDrawerVisible: Boolean,
    infoHudVisible: Boolean,
    seekPreviewActive: Boolean,
    osdVisible: Boolean,
    panelOpenedDirectlyToSub: Boolean = false,
    skipPromptVisible: Boolean = false,
    screenLocked: Boolean = false,
): PlayerBackAction = when {
    screenLocked -> PlayerBackAction.BLOCKED_BY_LOCK
    hasPanelSub && !panelOpenedDirectlyToSub -> PlayerBackAction.POP_PANEL_SUB
    hasPanel -> PlayerBackAction.CLOSE_PANEL
    episodeDrawerVisible -> PlayerBackAction.CLOSE_EPISODES
    infoHudVisible -> PlayerBackAction.CLOSE_INFO_HUD
    seekPreviewActive -> PlayerBackAction.CANCEL_SEEK_PREVIEW
    osdVisible -> PlayerBackAction.HIDE_OSD
    skipPromptVisible -> PlayerBackAction.DISMISS_SKIP_PROMPT
    else -> PlayerBackAction.EXIT_PLAYER
}

/** 窗口失焦暂停追踪器：仅恢复因失焦而被自动暂停的播放，绝不强行恢复用户手动暂停的视频。 */
internal class WindowFocusPlaybackTracker {
    private var pausedByWindowFocus = false

    /** 失去窗口焦点时调用；返回 true 表示调用方应执行 pause()。 */
    fun onFocusLost(wasPlayWhenReady: Boolean): Boolean {
        if (wasPlayWhenReady) {
            pausedByWindowFocus = true
            return true
        }
        pausedByWindowFocus = false
        return false
    }

    /** 重新获得窗口焦点时调用；返回 true 表示调用方应执行 play()。 */
    fun onFocusGained(): Boolean {
        val shouldResume = pausedByWindowFocus
        pausedByWindowFocus = false
        return shouldResume
    }

    fun reset() {
        pausedByWindowFocus = false
    }
}

/** 选集分段区间（≤15 集单段；16–100 集每 20 集一段；>100 集每 50 集一段）。 */
internal data class EpisodeRangeBucket(
    val startIndex: Int,
    val endIndexExclusive: Int,
    val label: String,
)

internal fun buildEpisodeRangeBuckets(episodes: List<LibraryItem>): List<EpisodeRangeBucket> {
    val total = episodes.size
    if (total == 0) return emptyList()
    val bucketSize = when {
        total <= 15 -> total
        total <= 100 -> 20
        else -> 50
    }
    val result = mutableListOf<EpisodeRangeBucket>()
    var start = 0
    while (start < total) {
        val end = (start + bucketSize).coerceAtMost(total)
        val firstNum = episodes[start].indexNumber ?: (start + 1)
        val lastNum = episodes[end - 1].indexNumber ?: end
        val label = if (firstNum == lastNum) "$firstNum" else "$firstNum-$lastNum"
        result += EpisodeRangeBucket(start, end, label)
        start = end
    }
    return result
}

internal fun findEpisodeBucketIndex(
    buckets: List<EpisodeRangeBucket>,
    episodes: List<LibraryItem>,
    currentItemId: String?,
): Int {
    if (buckets.isEmpty()) return 0
    val epIdx = currentItemId?.let { id -> episodes.indexOfFirst { it.id == id } } ?: -1
    if (epIdx < 0) return 0
    return buckets.indexOfFirst { epIdx in it.startIndex until it.endIndexExclusive }.coerceAtLeast(0)
}

/** 长按/连按快进退加速步进（1x → 2x → 4x，上限 120s）。 */
internal fun computeAcceleratedSeekStepMs(
    baseStepMs: Long,
    consecutiveCount: Int,
): Long {
    val base = baseStepMs.coerceAtLeast(5_000L)
    val multiplier = when {
        consecutiveCount >= 7 -> 4L
        consecutiveCount >= 3 -> 2L
        else -> 1L
    }
    return (base * multiplier).coerceAtMost(120_000L)
}

/** 2 秒双击返回防误触守卫。 */
internal class DoubleBackExitGuard(private val windowMs: Long = 2_000L) {
    private var lastPressAtMs: Long = -1L

    /** 返回 true 表示应立即退出播放页；false 表示首次按键仅显示「再按一次返回退出」提示。 */
    fun onBackPressed(nowMs: Long, enabled: Boolean): Boolean {
        if (!enabled) {
            lastPressAtMs = -1L
            return true
        }
        if (lastPressAtMs >= 0L && (nowMs - lastPressAtMs) in 0L..windowMs) {
            lastPressAtMs = -1L
            return true
        }
        lastPressAtMs = nowMs
        return false
    }

    fun reset() {
        lastPressAtMs = -1L
    }
}

/** 过滤 Wikipedia 消歧义页面（例如「西都可以指：…」）。 */
internal fun isWikipediaDisambiguation(pageType: String?, extract: String): Boolean {
    if (pageType.equals("disambiguation", ignoreCase = true)) return true
    val lower = extract.lowercase()
    return "可以指：" in extract || "可以指:" in extract || "may refer to:" in lower
}


