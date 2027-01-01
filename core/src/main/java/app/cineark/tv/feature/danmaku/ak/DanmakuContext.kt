package app.cineark.tv.feature.danmaku.ak

import app.cineark.tv.feature.danmaku.Danmaku
import app.cineark.tv.feature.danmaku.DanmakuMode
import kotlin.math.ceil

/** 判断是否为彩色弹幕（白色/近白及未指定颜色视为非彩色）。 */
internal fun isColoredDanmaku(d: Danmaku): Boolean {
    if (d.mode == DanmakuMode.COLOR) return true
    val rgb = d.color and 0x00FFFFFF
    if (rgb == 0 || rgb == 0x00FFFFFF) return false
    val r = (rgb ushr 16) and 0xFF
    val g = (rgb ushr 8) and 0xFF
    val b = rgb and 0xFF
    val maxCh = maxOf(r, g, b)
    val minCh = minOf(r, g, b)
    return !(r >= 0xE8 && g >= 0xE8 && b >= 0xE8 && (maxCh - minCh) < 20)
}

internal fun isDanmakuBlocked(d: Danmaku, cfg: DanmakuConfig): Boolean {
    if (cfg.blockTop && d.mode == DanmakuMode.TOP) return true
    if (cfg.blockBottom && d.mode == DanmakuMode.BOTTOM) return true
    if (cfg.blockColor && isColoredDanmaku(d)) return true
    if (cfg.blockedKeywords.isNotEmpty() && cfg.blockedKeywords.any { d.text.contains(it) }) return true
    return false
}

/** CJK 感知弹幕宽度估算：汉字约占 1.08 字宽、大写字母 0.76、其余 0.64，并留出描边与阴影余量防止同轨撞车。 */
internal fun estimateDanmakuTextWidth(text: String, fontSizePx: Float): Float {
    var width = 0f
    for (ch in text) {
        width += when {
            ch.code >= 0x2E80 -> fontSizePx * 1.08f
            ch in 'A'..'Z' -> fontSizePx * 0.76f
            else -> fontSizePx * 0.64f
        }
    }
    return (width + fontSizePx * 0.28f).coerceAtLeast(fontSizePx * 0.8f)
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
    private var laneIntervals = Array(0) { ArrayList<Float>(8) }
    private var bottomLaneIntervals = Array(0) { ArrayList<Float>(8) }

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
        val safeH = canvasHeight.coerceAtLeast(180)
        // 按短边基准缩放字号，避免竖屏高画布放大弹幕；仅在高度受限的窄幅横屏（safeH < 700）做温和修正，
        // 标准 720p/1080p/4K 横屏电视（safeH >= 700）统一按 safeH 缩放，避免 720p TV 盒子弹幕偏大。
        val fontRefPx = when {
            safeH < 600 && safeW > safeH -> maxOf(safeH * 1.45f, safeW * 0.48f).coerceAtMost(safeW * 0.62f)
            safeH < 700 && safeW > safeH -> maxOf(safeH.toFloat(), safeW * 0.62f)
            else -> minOf(safeW, safeH).toFloat()
        }
        val renderFontSize = cfg.fontSize * (fontRefPx / 1080f).coerceIn(0.62f, 2.0f)
        val laneHeight = renderFontSize * cfg.laneHeight
        val topMargin = renderFontSize * 0.35f
        val usableH = (safeH - topMargin).coerceAtLeast(laneHeight)
        val lanes = (usableH / laneHeight).toInt().coerceAtMost(cfg.maxLanes).coerceAtLeast(1)
        val lookbackMs = (24_000f / cfg.speedMultiplier).toLong().coerceIn(8_000L, 35_000L)
        if (changed || seek) {
            active.clear()
            next = timeline.firstCandidate(positionMs, minLookbackMs = lookbackMs)
            if (lanes != laneIntervals.size) {
                laneIntervals = Array(lanes) { ArrayList(8) }
                bottomLaneIntervals = Array(lanes) { ArrayList(8) }
            }
            previousConfig = cfg
            previousWidth = canvasWidth
            previousHeight = canvasHeight
        }
        previousMs = positionMs

        val baseSpeedPxPerSec = (safeW / 8.5f) * cfg.speedMultiplier
        val gapPx = renderFontSize * 1.85f * cfg.gapMultiplier.coerceAtLeast(0.4f)

        while (next < items.size && items[next].timeMs <= positionMs) {
            val d = items[next++]
            if (isDanmakuBlocked(d, cfg)) continue
            val scrolling = d.mode == DanmakuMode.ROLLING || d.mode == DanmakuMode.REVERSE
            if (!scrolling && positionMs > d.timeMs + d.durationMs) continue
            if (scrolling) {
                val textW = estimateDanmakuTextWidth(d.text, renderFontSize)
                val lengthFactor = 1f + (textW / safeW.toFloat()).coerceAtMost(0.5f) * 0.14f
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

        for (l in laneIntervals.indices) laneIntervals[l].clear()
        for (l in bottomLaneIntervals.indices) bottomLaneIntervals[l].clear()
        val ops = ArrayList<DrawOp>(active.size)
        var kept = 0
        var topSlot = 0

        fun hasOverlap(buckets: Array<ArrayList<Float>>, laneIdx: Int, startX: Float, endX: Float): Boolean {
            val intervals = buckets[laneIdx]
            var idx = 0
            while (idx + 1 < intervals.size) {
                val otherStart = intervals[idx]
                val otherEnd = intervals[idx + 1]
                if (startX < otherEnd + gapPx && endX + gapPx > otherStart) return true
                idx += 2
            }
            return false
        }

        fun laneHasOverlap(laneIdx: Int, startX: Float, endX: Float): Boolean =
            hasOverlap(laneIntervals, laneIdx, startX, endX)

        fun bottomLaneHasOverlap(laneIdx: Int, startX: Float, endX: Float): Boolean =
            hasOverlap(bottomLaneIntervals, laneIdx, startX, endX)

        fun recordInterval(laneIdx: Int, startX: Float, endX: Float) {
            val intervals = laneIntervals[laneIdx]
            intervals.add(startX)
            intervals.add(endX)
        }

        fun recordBottomInterval(laneIdx: Int, startX: Float, endX: Float) {
            val intervals = bottomLaneIntervals[laneIdx]
            intervals.add(startX)
            intervals.add(endX)
        }

        // 第一遍：先更新并锁定所有已入场弹幕的既有轨道（绝不中途垂直跳轨或凭空消失），同时登记其占用区间。
        for (i in active.indices) {
            val entry = active[i]
            val d = entry.item
            if (isDanmakuBlocked(d, cfg)) {
                entry.lane = Int.MIN_VALUE
                continue
            }
            val textW = estimateDanmakuTextWidth(d.text, renderFontSize)
            val reverse = d.mode == DanmakuMode.REVERSE
            val bottom = d.mode == DanmakuMode.BOTTOM
            val scrolling = reverse || d.mode == DanmakuMode.ROLLING
            if (scrolling) {
                val lengthFactor = 1f + (textW / safeW.toFloat()).coerceAtMost(0.5f) * 0.14f
                val itemSpeed = baseSpeedPxPerSec * lengthFactor
                val lifeMs = ceil(((safeW + textW) / itemSpeed) * 1000.0).toLong().coerceAtLeast(1000L)
                val elapsedMs = positionMs - d.timeMs
                if (elapsedMs < 0L || elapsedMs > lifeMs) {
                    entry.lane = Int.MIN_VALUE
                    continue
                }
                val travel = itemSpeed * (elapsedMs / 1000f)
                entry.x = if (reverse) travel - textW else safeW - travel
                if ((reverse && entry.x > safeW) || (!reverse && entry.x + textW < 0f)) {
                    entry.lane = Int.MIN_VALUE
                    continue
                }
                if (entry.lane in 0 until lanes) {
                    recordInterval(entry.lane, entry.x, entry.x + textW)
                }
            } else {
                if (positionMs > d.timeMs + d.durationMs) {
                    entry.lane = Int.MIN_VALUE
                    continue
                }
                entry.x = ((safeW - textW) / 2f).coerceAtLeast(0f)
                if (entry.lane in 0 until lanes) {
                    if (bottom) recordBottomInterval(entry.lane, entry.x, entry.x + textW)
                    else recordInterval(entry.lane, entry.x, entry.x + textW)
                }
            }
        }

        // 第二遍：保留已入场弹幕，并为新入场弹幕分配无重叠轨道（受 maxScreenCount 密度上限约束）。
        for (i in active.indices) {
            val entry = active[i]
            if (entry.lane == Int.MIN_VALUE) continue
            val d = entry.item
            val isExisting = entry.lane in 0 until lanes
            if (!isExisting && cfg.maxScreenCount > 0 && ops.size >= cfg.maxScreenCount) continue
            val textW = estimateDanmakuTextWidth(d.text, renderFontSize)
            val reverse = d.mode == DanmakuMode.REVERSE
            val bottom = d.mode == DanmakuMode.BOTTOM
            val scrolling = reverse || d.mode == DanmakuMode.ROLLING
            if (scrolling) {
                if (!isExisting) {
                    val startX = entry.x
                    val endX = entry.x + textW
                    var picked = -1
                    for (candidate in 0 until lanes) {
                        if (!laneHasOverlap(candidate, startX, endX)) {
                            picked = candidate
                            break
                        }
                    }
                    if (picked < 0) continue
                    entry.lane = picked
                    recordInterval(picked, startX, endX)
                }
            } else {
                if (!isExisting) {
                    val startX = entry.x
                    val endX = entry.x + textW
                    if (bottom) {
                        var picked = -1
                        for (slot in 0 until lanes) {
                            val candidate = (lanes - 1 - slot).coerceAtLeast(0)
                            if (!bottomLaneHasOverlap(candidate, startX, endX)) {
                                picked = candidate
                                break
                            }
                        }
                        if (picked < 0) continue
                        entry.lane = picked
                        recordBottomInterval(picked, startX, endX)
                    } else {
                        var picked = topSlot++ % lanes
                        if (laneHasOverlap(picked, startX, endX)) {
                            for (candidate in 0 until lanes) {
                                if (!laneHasOverlap(candidate, startX, endX)) {
                                    picked = candidate
                                    break
                                }
                            }
                        }
                        entry.lane = picked
                        recordInterval(picked, startX, endX)
                    }
                }
            }
            active[kept++] = entry
            val offset = topMargin + entry.lane * laneHeight + renderFontSize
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
            if (positionMs > d.timeMs + d.durationMs || isDanmakuBlocked(d, cfg)) continue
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
            if (positionMs > d.timeMs + d.durationMs || isDanmakuBlocked(d, cfg)) continue
            if (cfg.maxScreenCount > 0 && ops.size >= cfg.maxScreenCount) continue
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
    val blockTop: Boolean = false,
    val blockBottom: Boolean = false,
    val blockColor: Boolean = false,
    val gapMultiplier: Float = 1f,
    val maxScreenCount: Int = 0,
)
