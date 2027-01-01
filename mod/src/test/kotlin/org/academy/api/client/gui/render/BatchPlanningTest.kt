package org.academy.api.client.gui.render

import com.mojang.blaze3d.vertex.PoseStack
import org.academy.api.client.gui.command.FillRectDrawCommand
import org.academy.api.client.gui.command.PosColorRectDrawCommand
import org.academy.api.client.gui.command.SubmittedCommand
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.render.Render
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class BatchPlanningTest {
    private class Rect(
        pipeline: com.mojang.renderpearl.api.pipeline.RenderPipeline,
        width: Float = 10f
    ) : PosColorRectDrawCommand(pipeline, width, width, 1f, 1f, 1f, 1f, emptyList(), emptyList()) {
        override fun allowsReorder() = true
    }

    private fun op(
        pipeline: com.mojang.renderpearl.api.pipeline.RenderPipeline,
        x: Float,
        index: Int
    ): SubmittedCommand {
        val pose = PoseStack()
        pose.last().translate(x, 0f, 0f)
        return SubmittedCommand(Rect(pipeline), pose.last(), null, index)
    }

    @Test
    fun `reorder only crosses disjoint batches`() {
        val commands = listOf(
            op(Render.RenderPipelines.POS_COLOR, 0f, 0),
            op(Render.RenderPipelines.IMAGE, 100f, 1),
            op(Render.RenderPipelines.POS_COLOR, 200f, 2)
        )

        val batches = BatchProcessor.plan(
            commands,
            RenderMode.NORMAL,
            RenderViewport.UNBOUNDED,
            BatchProcessor.PlanningOptions(allowReorder = true, maxComparisons = 32)
        )

        assertEquals(2, batches.size)
        assertEquals(listOf(0, 2), batches[0].ops.map { it.commandIndex })
        assertEquals(listOf(1), batches[1].ops.map { it.commandIndex })
    }

    @Test
    fun `reorder keeps overlap in recorded order`() {
        val commands = listOf(
            op(Render.RenderPipelines.POS_COLOR, 0f, 0),
            op(Render.RenderPipelines.IMAGE, 100f, 1),
            op(Render.RenderPipelines.POS_COLOR, 100f, 2)
        )

        val batches = BatchProcessor.plan(
            commands,
            RenderMode.NORMAL,
            RenderViewport.UNBOUNDED,
            BatchProcessor.PlanningOptions(allowReorder = true, maxComparisons = 32)
        )

        assertEquals(3, batches.size)
        assertEquals(listOf(0), batches[0].ops.map { it.commandIndex })
        assertEquals(listOf(1), batches[1].ops.map { it.commandIndex })
        assertEquals(listOf(2), batches[2].ops.map { it.commandIndex })
    }

    @Test
    fun `comparison budget falls back to a new batch`() {
        val commands = listOf(
            op(Render.RenderPipelines.POS_COLOR, 0f, 0),
            op(Render.RenderPipelines.IMAGE, 100f, 1),
            op(Render.RenderPipelines.POS_COLOR, 200f, 2)
        )

        val batches = BatchProcessor.plan(
            commands,
            RenderMode.NORMAL,
            RenderViewport.UNBOUNDED,
            BatchProcessor.PlanningOptions(allowReorder = true, maxComparisons = 1)
        )

        assertEquals(3, batches.size)
    }

    @Test
    fun `both 128 quad permutations and a translucent overlap preserve every vertex in order`() {
        val natural = (0..127).toList()
        val farFirst = listOf(0, 127) + (1..126)
        for (order in listOf(natural, farFirst, farFirst.dropLast(1) + 0)) {
            val canvas = Canvas()
            for ((i, x) in order.withIndex()) {
                canvas.pose().pushPose()
                canvas.pose().translate(2f + 8 * x, 2f)
                canvas.submit(FillRectDrawCommand(4f, 4f, 1f, 0f, 0f, if (i == 127) 0.5f else 1f))
                canvas.pose().popPose()
            }
            val counters = sample(canvas.commands, BatchProcessor.PlanningOptions(maxComparisons = 2)) { batches ->
                val batch = batches.single()
                assertEquals(768, batch.indexCount)
                val data = batch.meshDataList.single().vertexBuffer()
                assertEquals(order.map { 2f + 8 * it }, order.indices.map { data.getFloat(it * 64) })
                assertEquals(127, data.get(127 * 64 + 15).toInt())
            }
            assertEquals(127L, counters["batchComparisons"])
            assertEquals(0L, counters["rectangleComparisons"])
            assertEquals(0L, counters["batchBudgetExhausted"])
        }
    }

    @Test
    fun `adjacent scans exhaust a fresh per operation budget on the real mesh path`() {
        val ops = List(7) { op(Render.RenderPipelines.POS_COLOR, it * 32f, it) }
        val counters = sample(ops, BatchProcessor.PlanningOptions(maxComparisons = 2)) { batches ->
            assertEquals(listOf(18, 18, 6), batches.map { it.indexCount })
        }
        assertEquals(10L, counters["rectangleComparisons"])
        assertEquals(2L, counters["batchBudgetExhausted"])
    }

    @Test
    fun `crossed rectangles count individually and custom commands are barriers`() {
        val a = Render.RenderPipelines.POS_COLOR
        val b = Render.RenderPipelines.IMAGE
        val ops = listOf(op(a, 0f, 0), op(b, 24f, 1), op(b, 48f, 2), op(b, 72f, 3), op(a, 96f, 4))
        fun plan(input: List<SubmittedCommand>, rectangles: Int, batches: Int = 8) =
            BatchProcessor.plan(
                input, RenderMode.NORMAL, RenderViewport.UNBOUNDED,
                BatchProcessor.PlanningOptions(true, rectangles, batches)
            ).map { batch -> batch.ops.map { it.commandIndex } }

        val unchanged = listOf(listOf(0), listOf(1, 2, 3), listOf(4))
        assertEquals(unchanged, plan(ops, 3))
        assertEquals(unchanged, plan(ops, 4, 1))
        assertEquals(listOf(listOf(0, 4), listOf(1, 2, 3)), plan(ops, 4))
        val barrier = object : PosColorRectDrawCommand(b, 4f, 4f, 1f, 1f, 1f, 1f, emptyList(), emptyList()) {}
        assertEquals(unchanged, plan(ops.map { if (it.commandIndex == 2) it.copy(command = barrier) else it }, 8))
        assertThrows<IllegalArgumentException> { Rect(Render.RenderPipelines.LEVEL_POS_COLOR_TRANGLES_ADDITIVE) }
    }

    @Test
    fun `clearing and reusing a canvas cannot submit the previous drawing`() {
        val canvas = Canvas()
        fun firstX(): Float = BatchProcessor.process(canvas.commands, NoUniforms).single().use {
            it.meshDataList.single().vertexBuffer().getFloat(0)
        }

        val fill = FillRectDrawCommand(4f, 4f, 1f, 1f, 1f, 1f)
        canvas.submit(fill)
        assertEquals(0f, firstX())
        canvas.clear()
        canvas.pose().translate(42f, 0f)
        canvas.submit(fill)
        assertEquals(42f, firstX())
    }

    @Test
    fun `stable normal command lists reuse the prepared batches`() {
        val canvas = Canvas()
        repeat(128) { index ->
            canvas.pose().pushPose()
            canvas.pose().translate(index * 8f, 0f)
            canvas.submit(FillRectDrawCommand(4f, 4f, 1f, 1f, 1f, 1f))
            canvas.pose().popPose()
        }
        val commands = canvas.commands.toList()
        val regions = canvas.blurRegions.toList()
        val cache = BatchProcessor.PlanCache()
        val window = UiSampleWindow(1, 2)
        val root = UiSampleWindow.Root("screen", "stable", 1, 1, 1)
        lateinit var first: List<BatchProcessor.Segment>
        lateinit var second: List<BatchProcessor.Segment>
        window.record(1, root) {
            first = BatchProcessor.prepare(
                commands,
                regions,
                RenderMode.NORMAL,
                RenderViewport.UNBOUNDED,
                BatchProcessor.PlanningOptions(),
                cache
            )
        }
        window.record(2, root.copy(rootGeneration = 2)) {
            second = BatchProcessor.prepare(
                commands,
                regions,
                RenderMode.NORMAL,
                RenderViewport.UNBOUNDED,
                BatchProcessor.PlanningOptions(),
                cache
            )
        }

        assertSame(first, second)
        assertSame(first.single().batches.single(), second.single().batches.single())
        assertEquals(127L, window.samples()[0].counters["batchComparisons"])
        assertEquals(1L, window.samples()[1].counters["batchPlanCacheHits"])
        assertEquals(0L, window.samples()[1].counters.getOrDefault("batchComparisons", 0L))
    }

    @Test
    fun `reference and changed command lists do not reuse a normal plan`() {
        val canvas = Canvas()
        canvas.submit(FillRectDrawCommand(10f, 10f, 1f, 1f, 1f, 1f))
        val commands = canvas.commands.toList()
        val regions = canvas.blurRegions.toList()
        val cache = BatchProcessor.PlanCache()
        val normal = BatchProcessor.prepare(
            commands, regions, RenderMode.NORMAL, RenderViewport.UNBOUNDED, BatchProcessor.PlanningOptions(), cache
        )
        val changed = BatchProcessor.prepare(
            commands.toList(),
            regions,
            RenderMode.NORMAL,
            RenderViewport.UNBOUNDED,
            BatchProcessor.PlanningOptions(),
            cache
        )
        val reference = BatchProcessor.prepare(
            commands, regions, RenderMode.REFERENCE, RenderViewport.UNBOUNDED, BatchProcessor.PlanningOptions(), cache
        )

        assertNotSame(normal, changed)
        assertNotSame(normal.single().batches.single(), changed.single().batches.single())
        assertNotSame(normal, reference)
    }

    private fun sample(
        commands: List<SubmittedCommand>,
        options: BatchProcessor.PlanningOptions,
        inspect: (List<PendingBatch>) -> Unit
    ): Map<String, Long> {
        val window = UiSampleWindow(1, 1)
        window.record(1, UiSampleWindow.Root("hud", "rects", 1, 1, 1)) {
            val batches = BatchProcessor.process(commands, NoUniforms, options = options)
            try {
                inspect(batches)
            } finally {
                batches.forEach(PendingBatch::close)
            }
        }
        return window.samples().single().counters
    }
}
