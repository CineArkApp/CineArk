package app.cineark.tv.feature.danmaku.ak

import app.cineark.tv.feature.danmaku.Danmaku
import app.cineark.tv.feature.danmaku.DanmakuMode
import kotlin.math.ceil

/** CJK 感知弹幕宽度估算：汉字约占 1.02 字宽，ASCII/数字约占 0.58 字宽。 */
internal fun estimateDanmakuTextWidth(text: String, fontSizePx: Float): Float {
    var width = 0f
    for (ch in text) {
        width += if (ch.code >= 0x2E80) fontSizePx * 1.02f else fontSizePx * 0.58f
    }
    return width.coerceAtLeast(fontSizePx * 0.6f)
}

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

    fun firstCandidate(positionMs: Long, minLookbackMs: Long = 0L): Int {
        var low = 0
        var high = items.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (lastEnd[mid] < positionMs) low = mid + 1 else high = mid
        }
        if (minLookbackMs <= 0L) return low
        val floorMs = positionMs - minLookbackMs
        var lo2 = 0
        var hi2 = items.size
        while (lo2 < hi2) {
            val mid = (lo2 + hi2) ushr 1
            if (items[mid].timeMs < floorMs) lo2 = mid + 1 else hi2 = mid
        }
        return minOf(low, lo2)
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
    private var forceResync = false
    private var laneX = FloatArray(0)

    var pendingDrawOps: List<DrawOp> = emptyList()
        private set

    val hasDanmaku: Boolean get() = timeline.items.isNotEmpty()

    /** 通知下一帧按目标时间戳重新计算在屏弹幕（用于时间轴偏移校准后的即时刷新）。 */
    fun requestResync() {
        forceResync = true
    }

    fun loadDanmaku(items: List<Danmaku>) {
        if (items.isNotEmpty()) replace(DanmakuTimeline(timeline.items + items))
    }

    internal fun replace(value: DanmakuTimeline) {
        timeline = value
        active.clear()
        previousConfig = null
        next = 0
        forceResync = false
        pendingDrawOps = emptyList()
    }

    fun clear() = replace(DanmakuTimeline(emptyList()))

    fun update(positionMs: Long, deltaTimeMs: Long, canvasWidth: Int, canvasHeight: Int) {
        val cfg = config
        val items = timeline.items
        if (items.isEmpty()) return
        val resized = canvasWidth != previousWidth || canvasHeight != previousHeight
        val changed = cfg != previousConfig || resized
        if (!changed && !forceResync && positionMs == previousMs) return
        if (cfg.speedMultiplier > 0f) {
            updateAdaptive(cfg, items, positionMs, canvasWidth, canvasHeight, changed)
        } else {
            updateLegacy(cfg, items, positionMs, deltaTimeMs, canvasWidth, canvasHeight, changed)
        }
    }

    /**
     * 自适应物理滚动模式（按画布宽高动态缩放字号与速度）：
     * - 滚动弹幕寿命严格由 `(canvasWidth + textWidth) / itemSpeed` 决定，绝不因来源固定 5000ms 而在屏中突兀消失；
     * - 位置由 `(positionMs - timeMs)` 确定性计算，顺播与跳转完全一致且防帧抖动；
     * - 顶部/底部固定弹幕水平居中并按原 `durationMs` 到期回收。
     */
    private fun updateAdaptive(
        cfg: DanmakuConfig,
        items: List<Danmaku>,
        positionMs: Long,
        canvasWidth: Int,
        canvasHeight: Int,
        changed: Boolean,
    ) {
        val seek = forceResync || positionMs < previousMs || positionMs - previousMs > 1000L
        forceResync = false
        val safeW = canvasWidth.coerceAtLeast(320)
        val safeH = canvasHeight.coerceAtLeast(360)
        val renderFontSize = cfg.fontSize * (safeH / 1080f).coerceIn(0.6f, 2.5f)
        val laneHeight = renderFontSize * cfg.laneHeight
        val lanes = (safeH / laneHeight).toInt().coerceAtMost(cfg.maxLanes).coerceAtLeast(1)
        val lookbackMs = (24_000f / cfg.speedMultiplier).toLong().coerceIn(8_000L, 35_000L)
        if (changed || seek) {
            active.clear()
            next = timeline.firstCandidate(positionMs, minLookbackMs = lookbackMs)
            if (lanes != laneX.size) laneX = FloatArray(lanes)
            previousConfig = cfg
            previousWidth = canvasWidth
            previousHeight = canvasHeight
        }
        previousMs = positionMs

        val baseSpeedPxPerSec = (safeW / 8.5f) * cfg.speedMultiplier
        val gapPx = renderFontSize * 1.2f

        while (next < items.size && items[next].timeMs <= positionMs) {
            val d = items[next++]
            if (cfg.blockedKeywords.any { d.text.contains(it) }) continue
            val scrolling = d.mode == DanmakuMode.ROLLING || d.mode == DanmakuMode.REVERSE
            if (!scrolling && positionMs > d.timeMs + d.durationMs) continue
            if (scrolling) {
                val textW = estimateDanmakuTextWidth(d.text, renderFontSize)
                val lengthFactor = 1f + (textW / safeW.toFloat()).coerceAtMost(0.6f) * 0.35f
                val itemSpeed = baseSpeedPxPerSec * lengthFactor
                val lifeMs = ceil(((safeW + textW) / itemSpeed) * 1000.0).toLong().coerceAtLeast(1000L)
                if (positionMs > d.timeMs + lifeMs) continue
            }
            active.add(Active(d, 0f))
        }
        if (active.isEmpty()) {
            pendingDrawOps = emptyList()
            return
        }

        laneX.fill(Float.NaN)
        val ops = ArrayList<DrawOp>(active.size)
        var kept = 0
        var topSlot = 0
        var bottomSlot = 0
        for (i in active.indices) {
            val entry = active[i]
            val d = entry.item
            val textW = estimateDanmakuTextWidth(d.text, renderFontSize)
            val reverse = d.mode == DanmakuMode.REVERSE
            val bottom = d.mode == DanmakuMode.BOTTOM
            val scrolling = reverse || d.mode == DanmakuMode.ROLLING
            if (scrolling) {
                val lengthFactor = 1f + (textW / safeW.toFloat()).coerceAtMost(0.6f) * 0.35f
                val itemSpeed = baseSpeedPxPerSec * lengthFactor
                val lifeMs = ceil(((safeW + textW) / itemSpeed) * 1000.0).toLong().coerceAtLeast(1000L)
                val elapsedMs = positionMs - d.timeMs
                if (elapsedMs < 0L || elapsedMs > lifeMs) continue
                val travel = itemSpeed * (elapsedMs / 1000f)
                entry.x = if (reverse) travel - textW else safeW - travel
                if (reverse) {
                    if (entry.x > safeW) continue
                } else {
                    if (entry.x + textW < 0f) continue
                }
                if (entry.lane < 0 || entry.lane >= lanes) {
                    entry.lane = laneX.indexOfFirst { trail ->
                        trail.isNaN() || (if (reverse) trail > gapPx else trail < safeW - gapPx)
                    }
                    if (entry.lane < 0) continue
                }
                val prevTrail = laneX[entry.lane]
                laneX[entry.lane] = if (reverse) {
                    if (prevTrail.isNaN()) entry.x else minOf(prevTrail, entry.x)
                } else {
                    val tail = entry.x + textW
                    if (prevTrail.isNaN()) tail else maxOf(prevTrail, tail)
                }
            } else {
                if (positionMs > d.timeMs + d.durationMs) continue
                entry.x = ((safeW - textW) / 2f).coerceAtLeast(0f)
                entry.lane = if (bottom) {
                    val slot = bottomSlot++ % lanes
                    (lanes - 1 - slot).coerceAtLeast(0)
                } else {
                    topSlot++ % lanes
                }
            }
            active[kept++] = entry
            val offset = entry.lane * laneHeight + renderFontSize
            val y = if (bottom) safeH - entry.lane.let { (lanes - 1 - it) * laneHeight + renderFontSize * 0.6f } else offset
            ops.add(DrawOp(d.text, entry.x, y, d.color, renderFontSize))
        }
        while (active.size > kept) active.removeAt(active.lastIndex)
        pendingDrawOps = ops
    }

    private fun updateLegacy(
        cfg: DanmakuConfig,
        items: List<Danmaku>,
        positionMs: Long,
        deltaTimeMs: Long,
        canvasWidth: Int,
        canvasHeight: Int,
        changed: Boolean,
    ) {
        val seek = forceResync || positionMs < previousMs || positionMs - previousMs > 1000L
        forceResync = false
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
    val speedMultiplier: Float = 0f,
)
