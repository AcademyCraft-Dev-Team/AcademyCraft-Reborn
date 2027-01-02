package org.academy.api.client.gui.render

import kotlin.math.abs
import org.academy.api.client.gui.command.FillRectDrawCommand
import org.academy.api.client.gui.command.SubmittedCommand
import org.academy.api.client.gui.drawable.ColorDrawable
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.frame.UiSampleWindow.Stage
import org.academy.api.client.gui.layout.MeasureSpec
import org.academy.api.client.gui.widget.*
import org.academy.api.client.hud.terminal.TerminalCursor
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class SubtreeCacheReplayTest {
    private class Fill : AbstractWidget() {
        override fun render(context: Canvas) {
            context.submit(FillRectDrawCommand(10f, 10f, 1f, 1f, 1f, 1f))
        }
    }

    private class OwnContentContainer : AbstractWidgetContainer() {
        var renderInternalCount = 0
            private set

        override fun generateDefaultLayoutParams(): WidgetContainer.LayoutParams = FrameLayoutWidget.LayoutParams()
        override fun generateLayoutParams(p: WidgetContainer.LayoutParams): WidgetContainer.LayoutParams =
            FrameLayoutWidget.LayoutParams(p)

        override fun checkLayoutParams(p: WidgetContainer.LayoutParams): Boolean = p is FrameLayoutWidget.LayoutParams

        override fun drawLocal(context: Canvas) {
            renderInternalCount++
            context.submit(FillRectDrawCommand(width, height, 1f, 1f, 1f, context.accumulatedAlpha))
        }
    }

    private fun FrameLayoutWidget.measureAndLayoutFixture(w: Float = 100f, h: Float = 100f) {
        measure(
            MeasureSpec(MeasureSpec.Mode.EXACTLY, w),
            MeasureSpec(MeasureSpec.Mode.EXACTLY, h)
        )
        layout(0f, 0f, w, h)
    }

    private fun pose(command: SubmittedCommand) = command.pose.pose()

    @Test
    fun `root placement changes advance the same generation as nested changes`() {
        val root = FrameLayoutWidget()
        val panel = FrameLayoutWidget()
        root.addChild("panel", panel)
        root.measureAndLayoutFixture(60f, 20f)
        root.render(Canvas())
        fun change(action: () -> Unit) {
            val previous = root.renderGeneration
            action()
            assertTrue(root.renderGeneration > previous)
        }
        change { root.alpha = 0.5f }
        change { root.translationX = 4f }
        change { root.revealX = 0.5f }
        change { root.clipChildren = false }
        change { panel.scrollBy(2f, 1f) }
        change { panel.bypassRenderCache = true }
        val previous = root.renderGeneration
        root.alpha = 0.5f
        assertEquals(previous, root.renderGeneration)
    }

    private fun DrawingCache.record(
        root: FrameLayoutWidget, generation: Long = 1, mode: RenderMode = RenderMode.NORMAL,
        overlay: ((Canvas) -> Unit)? = null
    ) = record(root, generation, RenderViewport(60, 20, 60f, 20f), 1f, mode, true, overlay) {
        it.pose().translate(root.translationX, root.translationY)
        it.drawWidget(root)
    }

    @Test
    fun `whole drawing reuse respects root transform reveal decorations and blur boundary`() {
        val root = FrameLayoutWidget()
        val fill = FillWidget(-1)
        root.addChild("fill", fill)
        root.addChild("blur", BlurPanelWidget(3f))
        root.measureAndLayoutFixture(60f, 20f)
        val cache = DrawingCache()
        val first = cache.record(root)
        assertSame(first, cache.record(root))
        assertEquals(1, first.regions.single().commandIndex)
        root.alpha = 0.5f
        root.translationX = 6f
        root.revealX = 0.5f
        val changed = cache.record(root)
        val command = changed.commands.single()
        assertEquals(0.5f, command.alphaMul)
        assertEquals(6f, pose(command).m30())
        assertEquals(ScissorRect(21f, 0f, 30f, 20f), command.scissorRect)
        assertEquals(21f, changed.regions.single().x)
        assertEquals(30f, changed.regions.single().width)
        assertEquals(60f, first.regions.single().width)
        assertSame(changed, cache.record(root))
        (fill.background as ColorDrawable).color = 0xff00ff00.toInt()
        val recolored = cache.record(root)
        assertNotSame(command.command, recolored.commands.single().command)
        assertSame(recolored, cache.record(root))
        assertNotSame(recolored.commands.single(), cache.record(root, 2).commands.single())
    }

    @Test
    fun `an initially empty dynamic sibling keeps running beside a reused branch and blur`() {
        var count = 0
        val dynamic = object : FrameLayoutWidget() {
            override fun renderInternal(context: Canvas) {
                super.renderInternal(context)
                if (++count > 2) context.submit(FillRectDrawCommand(count.toFloat(), 2f, 0f, 0f, 1f, 1f))
            }
        }
        val root = FrameLayoutWidget()
        val branch = FrameLayoutWidget()
        val nested = FrameLayoutWidget()
        val fill = FillWidget(-1)
        nested.addChild("first", fill)
        nested.addChild("second", FillWidget(-1))
        branch.addChild("nested", nested)
        root.addChild("dynamic", dynamic)
        root.addChild("branch", branch)
        root.addChild("blur", BlurPanelWidget(2f))
        root.addChild("top", FillWidget(-1))
        root.measureAndLayoutFixture(60f, 20f)
        val cache = DrawingCache()
        val window = UiSampleWindow(0, 7)
        val results = mutableListOf<DrawingCache.Drawing>()
        for (i in 0L..6L) {
            when (i) {
                4L -> root.alpha = 0.5f
                5L -> root.revealX = 0.5f
                6L -> fill.setColor(0xff0000ff.toInt())
            }
            window.record(i, UiSampleWindow.Root("test", "root", 1, 1, 1)) {
                measure(Stage.RECORD) { results.add(cache.record(root)) }
            }
        }
        assertEquals(7, count)
        assertEquals(listOf(2, 2, 3, 3, 3, 3, 3), results.map { it.regions.single().commandIndex })
        assertEquals(listOf(0L, 2L, 0L, 2L, 0L, 0L, 0L), window.samples().map { it.counters["branchCommands"] ?: 0L })
        results.forEach { assertEquals(it.commands.indices.toList(), it.commands.map(SubmittedCommand::commandIndex)) }
        assertSame(results[0].commands[0], results[1].commands[0])
        assertSame(results[2].commands[1], results[3].commands[1])
        assertNotSame(results[2].commands[0].command, results[3].commands[0].command)
        assertEquals(0.5f, results[4].commands[1].alphaMul)
        assertEquals(ScissorRect(15f, 0f, 30f, 20f), results[5].commands[1].scissorRect)
        assertNotSame(results[5].commands[1].command, results[6].commands[1].command)
    }

    @Test
    fun `cursor overlay is fresh even when the complete content branch is reused`() {
        val root = FrameLayoutWidget().apply {
            addChild("content", FillWidget(-1))
            measureAndLayoutFixture(60f, 20f)
        }
        val cache = DrawingCache()
        val first = cache.record(root, overlay = TerminalCursor(10.0, 6.0)::appendTo)
        val moved = cache.record(root, overlay = TerminalCursor(24.0, 4.0)::appendTo)
        assertSame(first.commands.first(), moved.commands.first())
        assertEquals(listOf(0, 1, 2), moved.commands.map(SubmittedCommand::commandIndex))
        assertEquals(listOf(0f, 8f, 8.5f), first.commands.map { pose(it).m30() })
        assertEquals(listOf(0f, 22f, 22.5f), moved.commands.map { pose(it).m30() })
        assertEquals(1, cache.record(root).commands.size)
    }

    @Test
    fun `trace reference and bypass never borrow a stale drawing`() {
        val root = FrameLayoutWidget()
        val fill = FillWidget(-1)
        root.addChild("fill", fill)
        root.measureAndLayoutFixture(60f, 20f)
        val cache = DrawingCache()
        val first = cache.record(root)
        val trace = UiSampleWindow(7, 1, true)
        trace.record(7, UiSampleWindow.Root("test", "root", 1, 1, 1)) {
            measure(Stage.RECORD) {
                assertEquals(7L, cache.record(root).commands.single().occurrence?.frameId)
            }
        }
        assertEquals(2, trace.samples().single().occurrences.size)
        assertNotSame(first.commands.single(), cache.record(root).commands.single())
        val reference = cache.record(root, mode = RenderMode.REFERENCE)
        assertNotSame(reference.commands.single(), cache.record(root).commands.single())
        fill.bypassRenderCache = true
        assertNotSame(cache.record(root).commands.single().command, cache.record(root).commands.single().command)
        fill.bypassRenderCache = false
        assertSame(cache.record(root), cache.record(root))
    }

    @Test
    fun `local content survives a singular transparent first placement`() {
        val box = OwnContentContainer().apply {
            layout(0f, 0f, 12f, 8f)
            origin = 0f
            scaleX = 0f
            alpha = 0f
        }
        val first = Canvas().also(box::render).commands.single()
        box.scaleX = -2f
        box.alpha = 0.5f
        val moved = Canvas().apply {
            pose().translate(30f, 4f)
            alpha().push(0.5f)
            box.render(this)
        }.commands.single()
        assertEquals(1, box.renderInternalCount)
        assertSame(first.command, moved.command)
        assertEquals(0f, first.alphaMul)
        assertEquals(0f, pose(first).m00())
        assertEquals(0.25f, moved.alphaMul)
        assertEquals(-2f, pose(moved).m00())
        assertEquals(30f, pose(moved).m30())
        assertTrue(pose(moved).isFinite)
    }

    @Test
    fun `static own content replay keeps identical poses`() {
        val root = FrameLayoutWidget()
        val box = OwnContentContainer()
        root.addChild("box", box)
        root.measureAndLayoutFixture()

        val ctx1 = Canvas()
        root.render(ctx1)
        val ctx2 = Canvas()
        root.render(ctx2)

        assertEquals(ctx1.commands.size, ctx2.commands.size)
        val a = pose(ctx1.commands.first())
        val b = pose(ctx2.commands.first())
        assertEquals(a.m30(), b.m30(), 1e-4f)
        assertEquals(a.m31(), b.m31(), 1e-4f)
        assertEquals(1, box.renderInternalCount, "静态内容应回放自身缓存, 不重录")
    }

    @Test
    fun `static replay at non-identity origin keeps world position`() {
        val root = FrameLayoutWidget()
        val box = OwnContentContainer()
        root.addChild("box", box)
        root.measureAndLayoutFixture()
        box.layout(30f, 40f, 80f, 90f)

        val ctx1 = Canvas()
        root.render(ctx1)
        assertEquals(30f, pose(ctx1.commands.first()).m30(), 1e-4f)
        assertEquals(40f, pose(ctx1.commands.first()).m31(), 1e-4f)

        val ctx2 = Canvas()
        root.render(ctx2)
        assertEquals(30f, pose(ctx2.commands.first()).m30(), 1e-4f, "fast path 不应把世界位姿丢成左上角")
        assertEquals(40f, pose(ctx2.commands.first()).m31(), 1e-4f)
        assertEquals(1, box.renderInternalCount)
    }

    @Test
    fun `translation recomposes cached own content without re-recording`() {
        val root = FrameLayoutWidget()
        val box = OwnContentContainer()
        root.addChild("box", box)
        root.measureAndLayoutFixture()

        val ctx1 = Canvas()
        root.render(ctx1)
        assertEquals(0f, pose(ctx1.commands.first()).m30(), 1e-4f)
        assertEquals(0f, pose(ctx1.commands.first()).m31(), 1e-4f)

        box.translationX = 10f
        box.translationY = 20f

        val ctx2 = Canvas()
        root.render(ctx2)
        val moved = pose(ctx2.commands.first())
        assertEquals(10f, moved.m30(), 1e-4f, "translation 应通过位姿重组反映")
        assertEquals(20f, moved.m31(), 1e-4f)
        assertEquals(1, box.renderInternalCount, "translation 不应触发重录 (RenderNode 重组)")
    }

    @Test
    fun `nested translation renders at correct positions`() {
        val root = FrameLayoutWidget()
        val outer = FrameLayoutWidget()
        val inner = FrameLayoutWidget()
        inner.addChild("fill", Fill())
        outer.addChild("inner", inner)
        root.addChild("outer", outer)
        root.measureAndLayoutFixture()

        val ctx1 = Canvas()
        root.render(ctx1)
        assertEquals(0f, pose(ctx1.commands.first()).m30(), 1e-4f)

        outer.translationX = 30f
        inner.translationY = 40f

        val ctx2 = Canvas()
        root.render(ctx2)
        val p = pose(ctx2.commands.first())
        assertEquals(30f, p.m30(), 1e-4f)
        assertEquals(40f, p.m31(), 1e-4f)
    }

    @Test
    fun `alpha change recomposes via alphaMul without re-recording`() {
        val root = FrameLayoutWidget()
        val box = OwnContentContainer()
        root.addChild("box", box)
        root.measureAndLayoutFixture()

        val ctx1 = Canvas()
        root.render(ctx1)
        assertEquals(1, box.renderInternalCount)
        assertEquals(1f, ctx1.commands.first().alphaMul, 1e-4f)

        box.alpha = 0.5f
        val ctx2 = Canvas()
        root.render(ctx2)
        assertEquals(1, box.renderInternalCount, "alpha 变化应通过 alphaMul 校正, 不重录")
        assertEquals(0.5f, ctx2.commands.first().alphaMul, 1e-4f)
    }

    @Test
    fun `nested alpha change corrects all cached levels`() {
        val root = FrameLayoutWidget()
        val outer = OwnContentContainer()
        val inner = OwnContentContainer()
        inner.addChild("fill", Fill())
        outer.addChild("inner", inner)
        root.addChild("outer", outer)
        root.measureAndLayoutFixture()

        val ctx1 = Canvas()
        root.render(ctx1)
        assertEquals(1, outer.renderInternalCount)
        assertEquals(1, inner.renderInternalCount)

        outer.alpha = 0.5f
        val ctx2 = Canvas()
        root.render(ctx2)
        assertEquals(1, outer.renderInternalCount, "外层 alpha 变化不应重录外层自身")
        assertEquals(1, inner.renderInternalCount, "外层 alpha 变化不应重录内层")
        assertEquals(0.5f, ctx2.commands.first().alphaMul, 1e-4f)
    }

    @Test
    fun `scale recomposes cached own content without re-recording`() {
        val root = FrameLayoutWidget()
        val box = OwnContentContainer()
        root.addChild("box", box)
        root.measureAndLayoutFixture()

        val ctx1 = Canvas()
        root.render(ctx1)
        assertEquals(1f, pose(ctx1.commands.first()).m00(), 1e-4f)

        box.scaleX = 2f
        box.scaleY = 2f

        val ctx2 = Canvas()
        root.render(ctx2)
        val scaled = pose(ctx2.commands.first())
        assertEquals(2f, scaled.m00(), 1e-4f, "scale 应通过位姿重组反映")
        assertEquals(2f, scaled.m11(), 1e-4f)
        assertEquals(1, box.renderInternalCount, "scale 不应触发重录 (RenderNode 重组)")
    }

    @Test
    fun `rotation recomposes cached own content without re-recording`() {
        val root = FrameLayoutWidget()
        val box = OwnContentContainer()
        root.addChild("box", box)
        root.measureAndLayoutFixture()

        val ctx1 = Canvas()
        root.render(ctx1)
        assertEquals(0f, pose(ctx1.commands.first()).m01(), 1e-4f)

        box.rotation = 90f

        val ctx2 = Canvas()
        root.render(ctx2)
        val rotated = pose(ctx2.commands.first())
        assertTrue(abs(rotated.m01()) > 0.5f, "rotation 应通过位姿重组反映 (m01 = ${rotated.m01()})")
        assertEquals(1, box.renderInternalCount, "rotation 不应触发重录 (RenderNode 重组)")
    }

    @Test
    fun `placement replay reuses unchanged commands while one sibling changes`() {
        val root = FrameLayoutWidget()
        val left = FillWidget(-1)
        val right = FillWidget(-1)
        root.addChild("left", left)
        root.addChild("right", right)
        root.measureAndLayoutFixture(60f, 20f)
        left.layout(0f, 0f, 20f, 20f)
        right.layout(20f, 0f, 40f, 20f)

        val placements = DrawingPlacements()
        val window = UiSampleWindow(0, 3)
        val key = UiSampleWindow.Root("screen", "placement", 1, 1, 1)
        fun draw(frame: Long): List<SubmittedCommand> {
            var result = emptyList<SubmittedCommand>()
            window.record(frame, key) {
                measure(Stage.RECORD) {
                    val canvas = Canvas()
                    canvas.recordWith(placements) { root.render(canvas) }
                    result = canvas.commands.toList()
                }
            }
            return result
        }

        val first = draw(0)
        val still = draw(1)
        right.alpha = 0.5f
        val changed = draw(2)

        assertEquals(2, first.size)
        assertSame(first[0], still[0])
        assertSame(first[1], still[1])
        assertSame(first[0], changed[0])
        assertNotSame(first[1], changed[1])
        assertEquals(1f, changed[0].alphaMul)
        assertEquals(0.5f, changed[1].alphaMul)
        assertEquals(listOf(0L, 2L, 1L), window.samples().map { it.counters["reusedPlacements"] ?: 0L })
    }
}
