package app.cineark.tv.feature.player

import androidx.media3.ui.AspectRatioFrameLayout
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaChapter
import app.cineark.tv.feature.server.MediaVersion
import java.util.Locale

/** 进度条片头/片尾高亮区间（归一化比例 0f..1f）。 */
data class SegmentMarkerRange(
    val kind: IntroKind,
    val startFrac: Float,
    val endFrac: Float,
)

fun computeSegmentMarkerRanges(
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

/** 格式化播放页主标题（单集显示「剧名 · S1:E58 集名」，若集名仅重复「第 N 集」则自动去重为「剧名 · S1:E1」）。 */
fun formatPlayerDisplayTitle(item: LibraryItem): String {
    if (item.type == ItemType.EPISODE) {
        val se = buildString {
            item.parentIndexNumber?.let { append("S$it:") }
            item.indexNumber?.let { append("E$it") }
        }
        val titleTail = if (se.isNotBlank()) {
            item.distinctEpisodeTitle().orEmpty()
        } else {
            item.name.trim()
        }
        val epPart = listOf(se, titleTail).filter { it.isNotBlank() }.joinToString(" ")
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
enum class PlayerBackAction {
    BLOCKED_BY_LOCK,
    POP_PANEL_SUB,
    CLOSE_PANEL,
    CLOSE_EPISODES,
    CLOSE_CHAPTERS,
    CLOSE_INFO_HUD,
    CANCEL_SEEK_PREVIEW,
    HIDE_OSD,
    DISMISS_AUTO_NEXT,
    DISMISS_SKIP_PROMPT,
    EXIT_PLAYER,
}

fun resolvePlayerBackAction(
    hasPanelSub: Boolean,
    hasPanel: Boolean,
    episodeDrawerVisible: Boolean,
    infoHudVisible: Boolean,
    seekPreviewActive: Boolean,
    osdVisible: Boolean,
    panelOpenedDirectlyToSub: Boolean = false,
    skipPromptVisible: Boolean = false,
    screenLocked: Boolean = false,
    chapterDrawerVisible: Boolean = false,
    autoNextCardVisible: Boolean = false,
): PlayerBackAction = when {
    screenLocked -> PlayerBackAction.BLOCKED_BY_LOCK
    hasPanelSub && !panelOpenedDirectlyToSub -> PlayerBackAction.POP_PANEL_SUB
    hasPanel -> PlayerBackAction.CLOSE_PANEL
    episodeDrawerVisible -> PlayerBackAction.CLOSE_EPISODES
    chapterDrawerVisible -> PlayerBackAction.CLOSE_CHAPTERS
    infoHudVisible -> PlayerBackAction.CLOSE_INFO_HUD
    seekPreviewActive -> PlayerBackAction.CANCEL_SEEK_PREVIEW
    osdVisible -> PlayerBackAction.HIDE_OSD
    autoNextCardVisible -> PlayerBackAction.DISMISS_AUTO_NEXT
    skipPromptVisible -> PlayerBackAction.DISMISS_SKIP_PROMPT
    else -> PlayerBackAction.EXIT_PLAYER
}

/** 窗口失焦暂停追踪器：仅恢复因失焦而被自动暂停的播放，绝不强行恢复用户手动暂停的视频。 */
class WindowFocusPlaybackTracker {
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




/** 解析遥控器方向键、媒体键与进度条统一使用的有效单次快进退步长（严格尊重所有显式档位，下限 5 秒）。 */
fun resolveEffectiveSeekStepMs(configuredSeekStepMs: Long): Long =
    configuredSeekStepMs.coerceAtLeast(5_000L)

/** 长按/连按快进退加速步进（1x → 2x → 4x，上限 120s）。 */
fun computeAcceleratedSeekStepMs(
    baseStepMs: Long,
    consecutiveCount: Int,
): Long {
    val base = resolveEffectiveSeekStepMs(baseStepMs)
    val multiplier = when {
        consecutiveCount >= 7 -> 4L
        consecutiveCount >= 3 -> 2L
        else -> 1L
    }
    return (base * multiplier).coerceAtMost(120_000L)
}

/** 2 秒双击返回防误触守卫。 */
class DoubleBackExitGuard(private val windowMs: Long = 2_000L) {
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

/** 播放器可视化章节列表展示项。 */
data class DisplayChapter(
    val index: Int,
    val title: String,
    val startMs: Long,
    val endMs: Long?,
    val markerBadge: String? = null,
    val serverIndex: Int = index,
    val imageTag: String? = null,
)

/** 是否存在可供快跳的章节（>= 2 个章节，或单个非 0 起点标记章节）。 */
fun hasNavigableChapters(chapters: List<MediaChapter>): Boolean =
    chapters.size > 1 || (chapters.size == 1 && chapters[0].startMs > 0L)

/** 格式化章节时间戳（< 1 小时显示 MM:SS，>= 1 小时显示 H:MM:SS）。 */
fun formatChapterTimestamp(ms: Long): String {
    val safeSec = ms.coerceAtLeast(0L) / 1000L
    val h = safeSec / 3600L
    val m = (safeSec % 3600L) / 60L
    val s = safeSec % 60L
    return if (h > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}

private fun resolveChapterMarkerBadge(markerType: String?): String? = when (markerType?.trim()?.lowercase(Locale.US)) {
    "introstart", "intro" -> "片头"
    "creditsstart", "credits", "outro", "outrostart" -> "片尾"
    "recapstart", "recap" -> "前情"
    else -> null
}

/** 将原始 MediaChapter 列表规范化为按起点升序排列、带区间终点的可视化章节项。 */
fun buildDisplayChapters(
    chapters: List<MediaChapter>,
    durationMs: Long = 0L,
): List<DisplayChapter> {
    if (chapters.isEmpty()) return emptyList()
    val sorted = chapters.withIndex().sortedBy { it.value.startMs.coerceAtLeast(0L) }
    return sorted.mapIndexed { idx, (origIdx, ch) ->
        val start = ch.startMs.coerceAtLeast(0L)
        val nextStart = sorted.getOrNull(idx + 1)?.value?.startMs?.coerceAtLeast(0L)
        val end = when {
            nextStart != null && nextStart > start -> nextStart
            durationMs > start -> durationMs
            else -> null
        }
        val title = ch.name.trim().ifBlank { "章节 ${idx + 1}" }
        DisplayChapter(
            index = idx,
            title = title,
            startMs = start,
            endMs = end,
            markerBadge = resolveChapterMarkerBadge(ch.markerType),
            serverIndex = ch.chapterIndex ?: origIdx,
            imageTag = ch.imageTag,
        )
    }
}

/** 根据实时播放进度（毫秒）命中当前所处章节下标；未进入首个章节或无章节时返回 -1。 */
fun resolveActiveChapterIndex(
    chapters: List<DisplayChapter>,
    positionMs: Long,
): Int {
    if (chapters.isEmpty()) return -1
    val pos = positionMs.coerceAtLeast(0L)
    return chapters.indexOfLast { pos >= it.startMs }
}




