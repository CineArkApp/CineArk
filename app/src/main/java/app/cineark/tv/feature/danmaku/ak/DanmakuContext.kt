package app.cineark.tv.feature.danmaku.ak

import app.cineark.tv.feature.danmaku.Danmaku
import app.cineark.tv.feature.danmaku.DanmakuMode

/** 排序及同一时刻的去重只在载入时做。前缀最大结束时间用于回退或跳转后找出仍在屏的弹幕。 */
internal class DanmakuTimeline(source: List<Danmaku>) {
    val items = source.sortedBy { it.timeMs }.distinctBy { it.timeMs to it.text }
    private val lastEnd = LongArray(items.size)

    init {
        var end = Long.MIN_VALUE
        items.forEachIndexed { i, item ->
            end = maxOf(end, item.timeMs + item.durationMs)
            lastEnd[i] = end
        }
    }

    fun firstCandidate(positionMs: Long): Int {
        var low = 0
        var high = items.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (lastEnd[mid] < positionMs) low = mid + 1 else high = mid
        }
        return low
    }
}

/** 载入完成后只在播放器主线程切换时间轴、推进布局。 */
class DanmakuContext(var config: DanmakuConfig = DanmakuConfig()) {
    data class DrawOp(val text: String, val x: Float, val y: Float, val color: Int, val size: Float)

    private class Active(val item: Danmaku, var x: Float, var lane: Int = -1)

    private var timeline = DanmakuTimeline(emptyList())
    private val active = ArrayList<Active>()
    private var next = 0
    private var previousMs = -1L
    private var previousConfig: DanmakuConfig? = null
    private var previousWidth = 0
    private var previousHeight = 0
    private var laneX = FloatArray(0)

    var pendingDrawOps: List<DrawOp> = emptyList()
        private set

    val hasDanmaku: Boolean get() = timeline.items.isNotEmpty()

    fun loadDanmaku(items: List<Danmaku>) {
        if (items.isNotEmpty()) replace(DanmakuTimeline(timeline.items + items))
    }

    internal fun replace(value: DanmakuTimeline) {
        timeline = value
        active.clear()
        previousConfig = null
        next = 0
        pendingDrawOps = emptyList()
    }

    fun clear() = replace(DanmakuTimeline(emptyList()))

    fun update(positionMs: Long, deltaTimeMs: Long, canvasWidth: Int, canvasHeight: Int) {
        val cfg = config
        val items = timeline.items
        if (items.isEmpty()) return
        val resized = canvasWidth != previousWidth || canvasHeight != previousHeight
        val changed = cfg != previousConfig || resized
        if (!changed && positionMs == previousMs) return
        val seek = positionMs < previousMs || positionMs - previousMs > 1000L
        val laneHeight = cfg.fontSize * cfg.laneHeight
        val lanes = (canvasHeight / laneHeight).toInt().coerceAtMost(cfg.maxLanes).coerceAtLeast(1)
        if (changed || seek) {
            active.clear()
            next = timeline.firstCandidate(positionMs)
            if (lanes != laneX.size) laneX = FloatArray(lanes)
            previousConfig = cfg
            previousWidth = canvasWidth
            previousHeight = canvasHeight
        }
        previousMs = positionMs

        // 顺播时仅访问刚到达的条目和上一帧在屏的条目。跳转时按目标时间还原滚动位置。
        val dx = cfg.scrollSpeed * (deltaTimeMs / 1000f)
        val existing = active.size
        while (next < items.size && items[next].timeMs <= positionMs) {
            val d = items[next++]
            if (positionMs > d.timeMs + d.durationMs || cfg.blockedKeywords.any { d.text.contains(it) }) continue
            val travel = cfg.scrollSpeed * ((positionMs - d.timeMs) / 1000f)
            val x = when (d.mode) {
                DanmakuMode.ROLLING -> canvasWidth - travel
                DanmakuMode.REVERSE -> travel - d.text.length * cfg.fontSize * 0.6f
                else -> 0f
            }
            active.add(Active(d, x))
        }
        if (active.isEmpty()) {
            pendingDrawOps = emptyList()
            return
        }

        laneX.fill(Float.NaN)
        val ops = ArrayList<DrawOp>(active.size)
        var kept = 0
        for (i in active.indices) {
            val entry = active[i]
            val d = entry.item
            if (positionMs > d.timeMs + d.durationMs) continue
            val reverse = d.mode == DanmakuMode.REVERSE
            val bottom = d.mode == DanmakuMode.BOTTOM
            if (reverse || d.mode == DanmakuMode.ROLLING) {
                if (i < existing) entry.x += if (reverse) dx else -dx
                if (entry.x > canvasWidth || entry.x + d.text.length * cfg.fontSize * 0.6f < 0f) continue
                if (entry.lane < 0) {
                    entry.lane = laneX.indexOfFirst { x ->
                        x.isNaN() || (if (reverse) x > canvasWidth * 0.3f else x < canvasWidth * 0.7f)
                    }
                    if (entry.lane < 0) continue
                }
                laneX[entry.lane] = entry.x
            } else {
                entry.lane = if (bottom) lanes - 1 else 0
            }
            active[kept++] = entry
            val offset = entry.lane * laneHeight + cfg.fontSize
            ops.add(DrawOp(d.text, entry.x, if (bottom) canvasHeight - offset else offset, d.color, cfg.fontSize))
        }
        while (active.size > kept) active.removeAt(active.lastIndex)
        pendingDrawOps = ops
    }
}

data class DanmakuConfig(
    val fontSize: Float = 48f,
    val laneHeight: Float = 1.4f,
    val maxLanes: Int = 9,
    val scrollSpeed: Float = 140f,
    val blockedKeywords: List<String> = emptyList(),
)
