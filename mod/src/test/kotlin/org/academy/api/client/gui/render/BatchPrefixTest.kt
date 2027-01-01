package org.academy.api.client.gui.render

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.renderpearl.api.textures.GpuSampler
import com.mojang.renderpearl.api.textures.GpuTextureView
import org.academy.api.client.gui.command.*
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.text.model.GlyphKind
import org.academy.api.client.gui.text.record.GlyphBatchDrawCommand
import org.academy.api.client.gui.text.record.GlyphQuad
import org.academy.api.client.gui.widget.RoundedRectWidget
import org.academy.api.client.render.Render
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.lang.reflect.Proxy

class BatchPrefixTest {
    private val viewport = RenderViewport(256, 128, 128f, 64f)
    private val options = BatchProcessor.PlanningOptions()
    private val clip = ScissorRect(0f, 0f, 96f, 48f)
    private val fill = FillRectDrawCommand(8f, 6f, 1f, 0.25f, 0.5f, 0.8f)
    private val sampler = fakeBinding<GpuSampler>()
    private val image = ImageDrawCommand(fakeBinding(), sampler, 8f, 6f, 0f, 0f, 1f, 1f, 1f, 1f, 1f, 1f)
    private val root = UiSampleWindow.Root("screen", "prefix", 1, 1, 1)

    private fun glyph(page: GpuTextureView = fakeBinding()) = GlyphBatchDrawCommand(
        GlyphKind.BITMAP, page,
        listOf(GlyphQuad(0f, 1f, 5f, 7f, 0.1f, 0f, 0.8f, 1f, 1f, 0.5f, 0.25f, 0.7f)),
        4f, 0f, sampler
    )

    private class Text(var runs: List<DrawCommand>) :
        DrawCommand(Render.RenderPipelines.BITMAP_TEXT, emptyList(), emptyList()), ExpandableDrawCommand {
        var requests = 0
        override fun expand(pose: PoseStack.Pose, alphaMul: Float, guiScale: Float): List<DrawCommand> {
            requests++
            return runs
        }

        override fun generateVertices(writer: VertexWriter, pose: PoseStack.Pose, alphaMul: Float) = error("expand")
    }

    private fun placed(command: DrawCommand, index: Int, x: Float = index * 9f): SubmittedCommand {
        val pose = PoseStack().last()
        pose.translate(x, 3f, 0f)
        return SubmittedCommand(command, pose, clip, index, 0.625f)
    }

    private fun verify(
        expanded: List<SubmittedCommand>, cache: BatchProcessor.PlanCache,
        regions: List<BlurRegion> = emptyList(), target: RenderViewport = viewport
    ): List<BatchProcessor.Segment> {
        val expected = BatchProcessor.prepare(expanded, regions, RenderMode.NORMAL, target, options)
        val actual = BatchProcessor.prepare(expanded, regions, RenderMode.NORMAL, target, options, cache)
        assertEquals(expected.map { it.regions }, actual.map { it.regions })
        for ((a, b) in expected.zip(actual)) {
            assertEquals(a.batches.size, b.batches.size)
            for ((left, right) in a.batches.zip(b.batches)) {
                assertEquals(left.coverage, right.coverage)
                assertEquals(left.ops.size, right.ops.size)
                for ((op, other) in left.ops.zip(right.ops)) {
                    assertEquals(op.commandIndex, other.commandIndex)
                    assertEquals(op.expansionIndex, other.expansionIndex)
                    assertSame(op.command.pipeline, other.command.pipeline)
                    assertEquals(op.command.textures, other.command.textures)
                    assertEquals(op.command.uniforms, other.command.uniforms)
                    assertEquals(op.pose.pose(), other.pose.pose())
                    assertEquals(op.pose.normal(), other.pose.normal())
                    assertEquals(op.scissorRect, other.scissorRect)
                    assertEquals(op.alphaMul, other.alphaMul)
                }
                checkNotNull(BatchProcessor.buildBatch(left, NoUniforms)).use { first ->
                    checkNotNull(BatchProcessor.buildBatch(right, NoUniforms)).use { second ->
                        assertEquals(first.indexCount, second.indexCount)
                        assertEquals(first.instanceCount, second.instanceCount)
                        assertEquals(first.slotIndices, second.slotIndices)
                        for ((x, y) in first.meshDataList.zip(second.meshDataList)) {
                            assertEquals(x.vertexBuffer(), y.vertexBuffer())
                        }
                    }
                }
            }
        }
        return actual
    }

    @Test
    fun `changing cursor after stable expanded text reuses only whole batches and can join the last one`() {
        val text = Text(listOf(glyph(), glyph()))
        val prefix = listOf(placed(fill, 0), placed(text, 1), placed(image, 2), placed(fill, 3))
        val cache = BatchProcessor.PlanCache()
        val window = UiSampleWindow(1, 2)
        fun frame(cursor: SubmittedCommand) =
            BatchProcessor.expandCommands(prefix + cursor, RenderMode.NORMAL, viewport)

        val first = frame(placed(image, 4))
        val old = verify(first, cache).single().batches
        val second = frame(placed(fill, 4, 42f))
        assertNotSame(first[1], second[1])
        assertSame(first[1].command, second[1].command)
        assertEquals(2, text.requests)
        window.record(1, root) {
            BatchProcessor.prepare(second, emptyList(), RenderMode.NORMAL, viewport, options)
        }
        window.record(2, root) {
            val batches = BatchProcessor.prepare(second, emptyList(), RenderMode.NORMAL, viewport, options, cache)
                .single().batches
            assertEquals(listOf(3, 4), batches.last().ops.map { it.commandIndex })
            assertEquals(42f, batches.last().ops.last().pose.pose().m30())
        }
        assertEquals(listOf(3), old[4].ops.map { it.commandIndex })
        assertEquals(5L, window.samples()[0].counters["batchComparisons"])
        assertEquals(1L, window.samples()[1].counters["batchComparisons"])
        verify(second, cache)
        verify(frame(placed(image, 4, 60f)), cache)
        verify(frame(placed(fill, 4, 65f)), cache)
        verify(frame(placed(fill, 4, 70f)), cache)
    }

    @Test
    fun `the latest expansion determines pages placement visibility and source indices`() {
        val first = glyph()
        val next = glyph()
        val text = Text(listOf(first, next))
        val backdrop = placed(fill, 0)
        val source = placed(text, 2)
        val tail = placed(fill, 3)
        val cache = BatchProcessor.PlanCache()
        fun draw(op: SubmittedCommand = source, target: RenderViewport = viewport): List<SubmittedCommand> {
            val expanded = BatchProcessor.expandCommands(listOf(backdrop, op, tail), RenderMode.NORMAL, target)
            return verify(expanded, cache, target = target).single().batches.flatMap { it.ops }
        }

        val old = draw()
        assertSame(old[1], draw()[1])
        text.runs = listOf(next, first)
        assertSame(next, draw()[1].command)
        assertEquals(0.25f, draw(source.copy(alphaMul = 0.25f))[1].alphaMul)
        assertEquals(18.25f, draw(placed(text, 2, 18.25f))[1].pose.pose().m30())
        assertEquals(6, draw(source.copy(commandIndex = 6))[1].commandIndex)
        assertEquals(2, draw(source.copy(scissorRect = ScissorRect(72f, 0f, 10f, 10f))).size)
        assertEquals(1, draw(target = RenderViewport(16, 16, 8f, 8f)).size)
        text.runs = emptyList()
        assertEquals(listOf(0, 3), draw().map { it.commandIndex })
        text.runs = listOf(glyph())
        assertEquals(listOf(0, 2, 3), draw().map { it.commandIndex })
        assertEquals(10, text.requests)
    }

    @Test
    fun `blur separates changed neighbors including missing slots and empty runs`() {
        val cache = BatchProcessor.PlanCache()
        val bg = placed(fill, 0)
        val text = Text(listOf(glyph(), glyph()))
        val label = placed(text, 2)
        val fg = placed(fill, 3)
        val effects = listOf(BlurRegion(0f, 0f, 10f, 10f, 3f, 3))
        for (index in 0..4) {
            if (index == 2) text.runs = emptyList()
            val input = listOf(
                if (index == 1) placed(fill, 0, 4f) else bg, label,
                if (index == 3) placed(fill, 3, 40f) else fg
            )
            val expanded = BatchProcessor.expandCommands(input, RenderMode.NORMAL, viewport)
            verify(expanded, cache)
            val plan = verify(expanded, cache, effects)
            assertEquals(3, plan.size)
            val expected = if (index < 2) listOf(0 to 0, 2 to 0, 2 to 1) else listOf(0 to 0)
            assertEquals(expected, plan[0].batches.flatMap { it.ops }.map { it.commandIndex to it.expansionIndex })
            assertEquals(effects, plan[1].regions)
            assertEquals(listOf(3), plan[2].indices)
        }
    }

    @Test
    fun `two roots alternate without cross hits and tracing reference and nondefault planning clear reuse`() {
        val a = BatchProcessor.PlanCache()
        val b = BatchProcessor.PlanCache()
        val ops = listOf(placed(fill, 0), placed(image, 1), placed(fill, 2))
        fun prepare(cache: BatchProcessor.PlanCache, mode: RenderMode = RenderMode.NORMAL, reorder: Boolean = false) =
            BatchProcessor.prepare(ops, emptyList(), mode, viewport, options.copy(allowReorder = reorder), cache)

        val left = prepare(a)
        val right = prepare(b)
        assertNotSame(left.first().batches.first(), right.first().batches.first())
        assertSame(left, prepare(a))
        assertSame(right, prepare(b))
        val trace = UiSampleWindow(1, 1, true)
        trace.record(1, root) { assertNotSame(left, prepare(a)) }
        assertNotSame(left.first().batches.first(), prepare(a).first().batches.first())
        assertTrue(prepare(b, RenderMode.REFERENCE).single().batches.all { it.ops.size == 1 })
        assertNotSame(right.first().batches.first(), prepare(b).first().batches.first())
        val last = prepare(b)
        prepare(b, reorder = true)
        assertNotSame(last.first().batches.first(), prepare(b).first().batches.first())
    }

    @Test
    fun `custom commands run again and failed expansion or upload cannot revive a previous plan`() {
        val contract = UiRecordingContract()
        val cache = contract.planCache
        val target = Any()
        val ops = listOf(placed(fill, 0), placed(image, 1))
        fun prepare(input: List<SubmittedCommand> = ops) =
            BatchProcessor.prepare(input, emptyList(), RenderMode.NORMAL, viewport, options, cache)
                .single().batches.first()

        var visits = 0
        val custom = object : DrawCommand(Render.RenderPipelines.POS_COLOR, emptyList(), emptyList()) {
            override fun localBounds() = fill.localBounds().also { visits++ }
            override fun generateVertices(writer: VertexWriter, pose: PoseStack.Pose, alphaMul: Float) = Unit
        }
        val withCustom = listOf(placed(custom, 0)) + ops
        repeat(2) { prepare(withCustom) }
        assertEquals(2, visits)
        val broken =
            object : DrawCommand(Render.RenderPipelines.POS_COLOR, emptyList(), emptyList()), ExpandableDrawCommand {
                override fun expand(pose: PoseStack.Pose, alphaMul: Float, guiScale: Float): List<DrawCommand> =
                    error("expand")

                override fun generateVertices(writer: VertexWriter, pose: PoseStack.Pose, alphaMul: Float) = Unit
            }
        val before = prepare()
        assertThrows<IllegalStateException> { prepare(ops + placed(broken, 2)) }
        assertNotSame(before, prepare())
        val packet = UiRecording(ops, emptyList(), viewport, 2f, 1)
        for (fail in listOf(false, true)) {
            val prior = prepare()
            fun submit() = contract.submit(packet, target, 1, 256, 128, false, {}) {
                assertSame(prior, prepare())
                if (fail) error("upload")
                false
            }
            if (fail) assertThrows<IllegalStateException> { submit() } else assertEquals(UploadResult.FAILED, submit())
            assertNotSame(prior, prepare())
        }
        for (reset in listOf<() -> Unit>(
            { contract.bindTarget(Any()) }, { contract.setActiveRootGeneration(2) },
            contract::invalidateRoot, contract::invalidateTarget, contract::invalidateResources, cache::clear
        )) {
            val prior = prepare()
            reset()
            assertNotSame(prior, prepare())
        }
    }

    @Test
    fun `colliding page and uniform hashes cannot extend a reused batch`() {
        fun page(): GpuTextureView = Proxy.newProxyInstance(
            javaClass.classLoader, arrayOf(GpuTextureView::class.java)
        ) { proxy, method, args ->
            when (method.name) {
                "hashCode" -> 7
                "equals" -> proxy === args!![0]
                "isClosed" -> false
                else -> error(method.name)
            }
        } as GpuTextureView

        fun rounded(width: Float, blur: Float): DrawCommand {
            val widget = RoundedRectWidget().apply {
                layout(0f, 0f, 10f, 10f)
                borderWidth = width
                shadowBlur = blur
            }
            return Canvas().also(widget::render).commands.single().command
        }
        for ((a, b) in listOf(glyph(page()) to glyph(page()), rounded(1f, 1.96875f) to rounded(1.03125f, 1f))) {
            val cache = BatchProcessor.PlanCache()
            val prefix = listOf(placed(fill, 0), placed(a, 1))
            val other = placed(b, 2, 40f)
            assertEquals(prefix.last().resourceKey, other.resourceKey)
            fun plan(ops: List<SubmittedCommand>) =
                BatchProcessor.prepare(ops, emptyList(), RenderMode.NORMAL, viewport, options, cache).single().batches

            val previous = plan(prefix)
            val changed = plan(prefix + other)
            assertSame(previous.last(), changed[1])
            assertEquals(3, changed.size)
            assertSame(b, changed.last().ops.single().command)
            val joined = plan(prefix + placed(a, 2, 40f))
            assertEquals(2, joined.size)
            assertEquals(2, joined.last().ops.size)
            assertEquals(1, previous.last().ops.size)
        }
    }

    @Test
    fun `an oversized plan clears the previous entry without retaining the new list`() {
        val cache = BatchProcessor.PlanCache()
        val small = listOf(placed(fill, 0), placed(image, 1))
        val large = List(BatchProcessor.PlanCache.LIMIT + 1) { placed(fill, it, 0f) }
        fun draw(ops: List<SubmittedCommand>) =
            BatchProcessor.prepare(ops, emptyList(), RenderMode.NORMAL, viewport, options, cache)
                .single().batches.first()

        val old = draw(small)
        assertNotSame(draw(large), draw(large))
        assertNotSame(old, draw(small))
    }
}
