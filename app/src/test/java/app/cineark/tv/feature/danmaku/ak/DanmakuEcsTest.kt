package app.cineark.tv.feature.danmaku.ak

import app.cineark.tv.feature.danmaku.Danmaku
import app.cineark.tv.feature.danmaku.DanmakuMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 弹幕 ak ECS 单元测试：证明 #14 时间窗激活与 #15 布局（入场边缘生成 / 滚动 / 回收）的真实行为。
 * 纯 JVM，无 Android 依赖。
 */
class DanmakuEcsTest {

    private fun dm(text: String, timeMs: Long, durMs: Long = 5000, mode: DanmakuMode = DanmakuMode.ROLLING) =
        Danmaku(id = text, text = text, timeMs = timeMs, durationMs = durMs, mode = mode, color = 0xFFFFFFFF.toInt())

    @Test
    fun `danmaku outside time window is not drawn`() {
        val ctx = DanmakuContext()
        // 一条 10s 处出现的弹幕
        ctx.loadDanmaku(listOf(dm("hello", timeMs = 10_000)))
        // 在 0s 推进：不应有任何可见弹幕
        ctx.update(positionMs = 0, deltaTimeMs = 0, canvasWidth = 1920, canvasHeight = 1080)
        assertEquals("t=0 时窗外弹幕不应渲染", 0, ctx.pendingDrawOps.size)
        // 推进到 11s（在 [10s,15s] 窗内）：应可见
        ctx.update(positionMs = 11_000, deltaTimeMs = 1000, canvasWidth = 1920, canvasHeight = 1080)
        assertEquals("t=11s 在窗内应渲染", 1, ctx.pendingDrawOps.size)
    }

    @Test
    fun `rolling danmaku spawns at right edge and scrolls left`() {
        val ctx = DanmakuContext()
        ctx.loadDanmaku(listOf(dm("go", timeMs = 0)))
        val W = 1920
        // 首帧：滚动弹幕应在右缘（x ≈ W，从屏幕外进入）
        ctx.update(positionMs = 0, deltaTimeMs = 0, canvasWidth = W, canvasHeight = 1080)
        val first = ctx.pendingDrawOps.firstOrNull()
        assertTrue("首帧应有一条弹幕", first != null)
        assertTrue("右进弹幕首帧 x 应在右缘附近 (x>=W*0.5)，实际=${first!!.x}", first.x >= W * 0.5f)
        // 推进若干帧：x 应向左减小
        val prevX = first.x
        repeat(20) { ctx.update(positionMs = it * 50L, deltaTimeMs = 50, canvasWidth = W, canvasHeight = 1080) }
        val last = ctx.pendingDrawOps.firstOrNull()
        assertTrue("滚动弹幕在有效时间窗内应持续可见", last != null && last.x < prevX)
    }

    @Test
    fun `danmaku is culled after scrolling off screen`() {
        val ctx = DanmakuContext()
        ctx.loadDanmaku(listOf(dm("x", timeMs = 0)))
        val W = 1920
        // 用大 dt 一直推到滚出左缘
        var drawn = false
        repeat(400) {
            ctx.update(positionMs = it * 100L, deltaTimeMs = 100, canvasWidth = W, canvasHeight = 1080)
            if (ctx.pendingDrawOps.isNotEmpty()) drawn = true
        }
        assertTrue("过程中应至少渲染过一次", drawn)
        assertEquals("滚出屏幕后应被回收（无可见弹幕）", 0, ctx.pendingDrawOps.size)
    }

    @Test
    fun seekPreservesLongWindowsAndInclusiveEnd() {
        val ctx = DanmakuContext()
        ctx.loadDanmaku(listOf(dm("late", 6000), dm("short", 3000, 50), dm("long", 1000, 6000)))
        ctx.update(7000, 7000, 1920, 1080)
        assertEquals(listOf("long", "late"), ctx.pendingDrawOps.map { it.text })
        ctx.update(7001, 1, 1920, 1080)
        assertEquals("late", ctx.pendingDrawOps.single().text)
        ctx.update(3000, 0, 1920, 1080)
        assertEquals(listOf("long", "short"), ctx.pendingDrawOps.map { it.text })
        ctx.update(1000, 0, 1920, 1080)
        assertEquals(1920f, ctx.pendingDrawOps.single().x, 0.001f)
    }

    @Test
    fun duplicateAndBlockedItemsDoNotHideLaterFramesOrReloads() {
        val ctx = DanmakuContext(DanmakuConfig(blockedKeywords = listOf("skip")))
        ctx.loadDanmaku(listOf(dm("one", 0), dm("skip me", 0), dm("one", 0)))
        ctx.loadDanmaku(listOf(dm("one", 20)))
        ctx.update(40, 40, 1920, 1080)
        assertEquals(listOf("one", "one"), ctx.pendingDrawOps.map { it.text })
        val paused = ctx.pendingDrawOps
        ctx.update(40, 0, 1920, 1080)
        assertTrue(paused === ctx.pendingDrawOps)
        ctx.config = ctx.config.copy(blockedKeywords = emptyList())
        ctx.update(40, 0, 1920, 1080)
        assertEquals(3, ctx.pendingDrawOps.size)
        ctx.clear()
        assertTrue(ctx.pendingDrawOps.isEmpty())
        ctx.loadDanmaku(listOf(dm("one", 0)))
        ctx.update(40, 0, 1920, 1080)
        assertEquals("one", ctx.pendingDrawOps.single().text)
    }

    @Test
    fun reverseScrollExitsOnceAndReappearsOnSeek() {
        val ctx = DanmakuContext(DanmakuConfig(scrollSpeed = 400f))
        ctx.loadDanmaku(listOf(dm("x", 0, 10000, DanmakuMode.REVERSE)))
        ctx.update(0, 0, 128, 128)
        assertTrue(ctx.pendingDrawOps.single().x < 0)
        ctx.update(200, 200, 128, 128)
        assertTrue(ctx.pendingDrawOps.single().x > 0)
        ctx.update(600, 400, 128, 128)
        ctx.update(640, 40, 128, 128)
        assertTrue(ctx.pendingDrawOps.isEmpty())
        ctx.update(100, 0, 128, 128)
        assertEquals(1, ctx.pendingDrawOps.size)
    }

    @Test
    fun fixedCommentsMatchAFullScanAcrossRandomSeeks() {
        val random = kotlin.random.Random(42)
        val items = List(2000) { i -> dm("#$i", random.nextLong(120000), random.nextLong(9000), DanmakuMode.TOP) }
        val ctx = DanmakuContext()
        ctx.loadDanmaku(items)
        var prev = 0L
        repeat(150) { frame ->
            val time = if (frame % 5 == 0) random.nextLong(130000) else prev + 40
            ctx.update(time, (time - prev).coerceAtLeast(0L), 1920, 1080)
            val expected = items.filter { time in it.timeMs..(it.timeMs + it.durationMs) }.sortedBy { it.timeMs }
            assertEquals(expected.map { it.text }, ctx.pendingDrawOps.map { it.text })
            prev = time
        }
    }
}
