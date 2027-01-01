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

    @Test
    fun adaptiveRollingCrossesFullScreenPastRaw5sDurationOn1080pAnd4K() {
        val sampleText = "这条中文弹幕应该完整滑过屏幕直到左侧离开"
        for ((w, h) in listOf(1920 to 1080, 3840 to 2160)) {
            val ctx = DanmakuContext(DanmakuConfig(fontSize = 42f, speedMultiplier = 1.0f))
            ctx.loadDanmaku(listOf(dm(sampleText, timeMs = 0L, durMs = 5000L, mode = DanmakuMode.ROLLING)))
            ctx.update(positionMs = 0L, deltaTimeMs = 0L, canvasWidth = w, canvasHeight = h)
            val startOp = ctx.pendingDrawOps.single()
            assertEquals("首帧应从画布最右侧入场 ($w×$h)", w.toFloat(), startOp.x, 0.5f)

            // 即使来源标注 durationMs=5000ms，在 6s 和 8s 时弹幕仍未完全离屏，绝不能提前消失。
            var crossedLeftEdge = false
            var lastX = startOp.x
            var stillVisibleAt6s = false
            var stillVisibleAt8s = false
            for (t in 200L..18_000L step 200L) {
                ctx.update(positionMs = t, deltaTimeMs = 200L, canvasWidth = w, canvasHeight = h)
                val op = ctx.pendingDrawOps.firstOrNull()
                if (op != null) {
                    assertTrue("弹幕应持续向左移动 ($w×$h t=$t)", op.x < lastX)
                    lastX = op.x
                    if (op.x < 0f) crossedLeftEdge = true
                    if (t == 6000L) stillVisibleAt6s = true
                    if (t == 8000L) stillVisibleAt8s = true
                }
            }
            assertTrue("t=6000ms 时弹幕不应因 5s 截断而消失 ($w×$h)", stillVisibleAt6s)
            assertTrue("t=8000ms 时弹幕不应提前消失 ($w×$h)", stillVisibleAt8s)
            assertTrue("弹幕必须滑过左边界后再回收 ($w×$h, lastX=$lastX)", crossedLeftEdge)
            assertTrue("滑出屏幕后应已回收 ($w×$h)", ctx.pendingDrawOps.isEmpty())
        }
    }

    @Test
    fun adaptiveSpeedMultiplierScalesTraversalAndSeekRestoresInFlightRolling() {
        val text = "速度倍率测试弹幕"
        val slow = DanmakuContext(DanmakuConfig(fontSize = 42f, speedMultiplier = 0.75f))
        val fast = DanmakuContext(DanmakuConfig(fontSize = 42f, speedMultiplier = 1.5f))
        slow.loadDanmaku(listOf(dm(text, timeMs = 0L, durMs = 5000L)))
        fast.loadDanmaku(listOf(dm(text, timeMs = 0L, durMs = 5000L)))

        slow.update(positionMs = 4000L, deltaTimeMs = 4000L, canvasWidth = 1920, canvasHeight = 1080)
        fast.update(positionMs = 4000L, deltaTimeMs = 4000L, canvasWidth = 1920, canvasHeight = 1080)
        val slowX = slow.pendingDrawOps.single().x
        val fastX = fast.pendingDrawOps.single().x
        assertTrue("1.5× 应比 0.75× 走得更靠左: fastX=$fastX slowX=$slowX", fastX < slowX)

        // 直接跳转到 t=6500ms（超出原始 5000ms），0.75× 在屏弹幕必须被恢复且位于屏内偏左位置。
        val seekCtx = DanmakuContext(DanmakuConfig(fontSize = 42f, speedMultiplier = 0.75f))
        seekCtx.loadDanmaku(listOf(dm(text, timeMs = 0L, durMs = 5000L)))
        seekCtx.update(positionMs = 6500L, deltaTimeMs = 0L, canvasWidth = 1920, canvasHeight = 1080)
        val restored = seekCtx.pendingDrawOps.single()
        assertTrue("跳转至 t=6500ms 应恢复在屏弹幕且 x<1920: x=${restored.x}", restored.x < 1920f && restored.x > -500f)
    }

    @Test
    fun adaptiveFixedCommentsAreCenteredAndRespectDuration() {
        val ctx = DanmakuContext(DanmakuConfig(fontSize = 42f, speedMultiplier = 1.0f))
        ctx.loadDanmaku(
            listOf(
                dm("顶部固定", timeMs = 1000L, durMs = 4000L, mode = DanmakuMode.TOP),
                dm("底部固定", timeMs = 1000L, durMs = 4000L, mode = DanmakuMode.BOTTOM),
            ),
        )
        ctx.update(positionMs = 2000L, deltaTimeMs = 1000L, canvasWidth = 1920, canvasHeight = 1080)
        assertEquals(2, ctx.pendingDrawOps.size)
        val topOp = ctx.pendingDrawOps.first { it.text == "顶部固定" }
        val bottomOp = ctx.pendingDrawOps.first { it.text == "底部固定" }
        val expectedW = estimateDanmakuTextWidth("顶部固定", 42f)
        assertEquals((1920f - expectedW) / 2f, topOp.x, 1.0f)
        assertTrue("顶部弹幕应在画面上方", topOp.y < 200f)
        assertTrue("底部弹幕应在画面下方", bottomOp.y > 900f)

        ctx.update(positionMs = 5100L, deltaTimeMs = 100L, canvasWidth = 1920, canvasHeight = 1080)
        assertTrue("超过原始 durationMs 的固定弹幕应回收", ctx.pendingDrawOps.isEmpty())
    }

    @Test
    fun requestResyncRefreshesPausedFrameImmediatelyOnOffsetShift() {
        val ctx = DanmakuContext(DanmakuConfig(fontSize = 42f, speedMultiplier = 1.0f))
        ctx.loadDanmaku(
            listOf(
                dm("早段弹幕", timeMs = 8_000L, durMs = 2_000L, mode = DanmakuMode.TOP),
                dm("晚段弹幕", timeMs = 12_000L, durMs = 2_000L, mode = DanmakuMode.TOP),
            ),
        )
        // 视频停在 10s，offset=0：两者均不在 [timeMs, timeMs+durMs] 窗内？注意早段 8s..10s 刚好在边界可见
        ctx.update(positionMs = 10_500L, deltaTimeMs = 0L, canvasWidth = 1920, canvasHeight = 1080)
        assertTrue(ctx.pendingDrawOps.isEmpty())

        // 模拟用户调时间轴偏移 +2000ms（延后 2s -> effectivePos = 8_500ms）并触发重同步
        ctx.requestResync()
        ctx.update(positionMs = 8_500L, deltaTimeMs = 0L, canvasWidth = 1920, canvasHeight = 1080)
        assertEquals(listOf("早段弹幕"), ctx.pendingDrawOps.map { it.text })

        // 再模拟用户调时间轴偏移 -2000ms（提前 2s -> effectivePos = 12_500ms）
        ctx.requestResync()
        ctx.update(positionMs = 12_500L, deltaTimeMs = 0L, canvasWidth = 1920, canvasHeight = 1080)
        assertEquals(listOf("晚段弹幕"), ctx.pendingDrawOps.map { it.text })
    }

    @Test
    fun portraitCanvasDoesNotOverscaleFontAndBurstSeekAvoidsSameLaneOverlap() {
        val ctx = DanmakuContext(DanmakuConfig(fontSize = 42f, speedMultiplier = 1.0f, maxLanes = 6))
        ctx.loadDanmaku(
            listOf(
                dm("第一条密集弹幕测试", timeMs = 1_000L),
                dm("第二条密集弹幕测试", timeMs = 1_100L),
                dm("第三条密集弹幕测试", timeMs = 1_200L),
            ),
        )
        // 即使传入竖屏高画布 1440x3168，字号也不得按 3168 放大成 105px 巨字
        ctx.update(positionMs = 4_000L, deltaTimeMs = 0L, canvasWidth = 1440, canvasHeight = 3168)
        assertEquals(3, ctx.pendingDrawOps.size)
        assertTrue("竖屏字号应按短边定标而非按 3168 暴涨: ${ctx.pendingDrawOps[0].size}", ctx.pendingDrawOps[0].size <= 60f)
        // 跳转/旋转瞬间 3 条相近时刻的在屏滚动弹幕必须错开到不同轨道，绝不重叠
        val ys = ctx.pendingDrawOps.map { it.y }.toSet()
        assertEquals("三条同时刻滚动弹幕应分配到 3 条不重叠轨道", 3, ys.size)
    }

    @Test
    fun flyingRollingDanmakuKeepsLockedLaneAndNeverDisappearsUnderBurst() {
        val ctx = DanmakuContext(DanmakuConfig(fontSize = 42f, speedMultiplier = 1.0f, maxLanes = 3))
        val items = mutableListOf(
            dm("先入场的长弹幕甲", timeMs = 0L, durMs = 5_000L),
            dm("先入场的长弹幕乙", timeMs = 100L, durMs = 5_000L),
        )
        // t=1500ms 后密集涌入 12 条新弹幕，超过 maxLanes=3 上限
        repeat(12) { idx ->
            items += dm("突发密集弹幕_$idx", timeMs = 1_500L + idx * 40L, durMs = 5_000L)
        }
        ctx.loadDanmaku(items)
        ctx.update(positionMs = 500L, deltaTimeMs = 500L, canvasWidth = 1920, canvasHeight = 1080)
        val initialYByText = ctx.pendingDrawOps.associate { it.text to it.y }
        assertEquals(2, initialYByText.size)

        // 密集弹幕涌入后的连续多帧：已在飞的甲/乙绝不得换道跳变，也不得中途消失
        for (t in 1_600L..4_200L step 200L) {
            ctx.update(positionMs = t, deltaTimeMs = 200L, canvasWidth = 1920, canvasHeight = 1080)
            val opsByText = ctx.pendingDrawOps.associateBy { it.text }
            for ((text, lockedY) in initialYByText) {
                val op = opsByText[text]
                assertTrue("在飞弹幕「$text」在 t=$t 不得中途消失", op != null)
                assertEquals("在飞弹幕「$text」在 t=$t 不得中途换道", lockedY, op!!.y, 0.01f)
            }
        }
    }

    @Test
    fun hd720pCanvasDoesNotInflateFontSizeBy21Percent() {
        val ctx = DanmakuContext(DanmakuConfig(fontSize = 42f, speedMultiplier = 1.0f))
        ctx.loadDanmaku(listOf(dm("720p盒端字号测试", timeMs = 0L, durMs = 5_000L)))
        ctx.update(positionMs = 500L, deltaTimeMs = 500L, canvasWidth = 1280, canvasHeight = 720)
        val op720 = ctx.pendingDrawOps.single()
        // 720p 上 42f * (720 / 1080) = 28f；若误套用移动端 1.21x 放大则会变成 ~33.9f
        assertEquals("720p TV 应保持原生 28px 比例字号而非移动端 1.21x 放大", 28f, op720.size, 0.5f)
    }

    @Test
    fun bottomFixedDanmakuAcrossFramesUseDistinctLanesWithoutOverlap() {
        val ctx = DanmakuContext(DanmakuConfig(fontSize = 42f, speedMultiplier = 1.0f, maxLanes = 6))
        ctx.loadDanmaku(
            listOf(
                dm("底部弹幕甲", timeMs = 0L, durMs = 4_000L, mode = DanmakuMode.BOTTOM),
                dm("底部弹幕乙", timeMs = 500L, durMs = 4_000L, mode = DanmakuMode.BOTTOM),
            ),
        )
        ctx.update(positionMs = 200L, deltaTimeMs = 200L, canvasWidth = 1920, canvasHeight = 1080)
        assertEquals(1, ctx.pendingDrawOps.size)
        val firstY = ctx.pendingDrawOps.single().y

        ctx.update(positionMs = 700L, deltaTimeMs = 500L, canvasWidth = 1920, canvasHeight = 1080)
        assertEquals("跨帧入场的两条底部弹幕应同时在场", 2, ctx.pendingDrawOps.size)
        val byText = ctx.pendingDrawOps.associateBy { it.text }
        assertEquals("先入场的底部弹幕应保持原轨道不跳变", firstY, byText.getValue("底部弹幕甲").y, 0.01f)
        val diffY = kotlin.math.abs(byText.getValue("底部弹幕甲").y - byText.getValue("底部弹幕乙").y)
        assertTrue("跨帧入场的底部弹幕应分配不同轨道防重叠，实际 y 差值=$diffY", diffY >= 20f)
    }
}
