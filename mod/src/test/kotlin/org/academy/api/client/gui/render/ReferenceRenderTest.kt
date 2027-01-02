package org.academy.api.client.gui.render

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.renderpearl.api.buffers.GpuBufferSlice
import net.minecraft.client.renderer.DynamicGpuDataStorage.DynamicGpuData
import org.academy.api.client.gui.command.*
import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.text.record.SubRunBuilder
import org.academy.api.client.gui.widget.FillWidget
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.RoundedRectWidget
import org.academy.api.client.hud.ability.CpBarGeometry
import org.academy.api.client.hud.ability.CpDisplayController
import org.academy.api.client.render.Render
import org.academy.api.client.render.TextureBinding
import org.academy.api.client.render.UniformPayload
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

internal object NoUniforms : BatchProcessor.UboUploader {
    override fun <T : DynamicGpuData> upload(payload: UniformPayload<T>): GpuBufferSlice = error(payload.name)
}

internal fun PendingBatch.bytes(): ByteArray {
    val buffer = meshDataList.single().vertexBuffer().duplicate()
    return ByteArray(buffer.remaining()).also { buffer.get(it) }
}

class ReferenceRenderTest {
    private val white = FillRectDrawCommand(10f, 10f, 1f, 1f, 1f, 1f)

    @Test
    fun `local placement stays isolated from children in both modes and after recording failure`() {
        var fail = true
        val root = object : FrameLayoutWidget() {
            override fun drawLocal(context: Canvas) {
                context.pose().translate(3f, 1f)
                context.submit(white)
                if (fail) error("local")
            }
        }
        root.addChild("fill", FillWidget(-1))
        root.layoutIfDirty(20f, 12f)
        val canvas = Canvas()
        assertThrows<IllegalStateException> { root.render(canvas) }
        assertTrue(canvas.commands.isEmpty())
        fail = false
        for (target in listOf(canvas, Canvas(), Canvas(RenderMode.REFERENCE), Canvas())) {
            target.pose().translate(4f, 0f)
            root.render(target)
            assertEquals(listOf(7f, 4f), target.commands.map { it.pose.pose().m30() })
            assertEquals(listOf(0, 1), target.commands.map { it.commandIndex })
        }
    }

    @Test
    fun `custom CP bar keeps its captured edge and alpha in both mesh paths`() {
        val controller = CpDisplayController().apply { updateProgress(0.5f, 16f) }
        val canvas = Canvas()
        canvas.pose().translate(3f, 4f)
        controller.render(canvas, CpBarGeometry(160f, 32f), fakeBinding(), fakeBinding(), 255, 128, 0, 0.5f, 1f)
        controller.updateProgress(1f, 100f)
        fun mesh(mode: RenderMode) = BatchProcessor.process(canvas.commands, NoUniforms, mode).single().use {
            val data = it.meshDataList.single().vertexBuffer()
            assertEquals(6, it.indexCount)
            assertEquals(74.625f, data.getFloat(0))
            assertEquals(9.25f, data.getFloat(4))
            assertEquals(127, data.get(23).toInt())
            it.bytes()
        }
        assertArrayEquals(mesh(RenderMode.REFERENCE), mesh(RenderMode.NORMAL))
    }

    @Test
    fun `custom command keeps the bindings used to calculate the submitted key`() {
        val texture = TextureBinding("Sampler0", fakeBinding(), fakeBinding())
        val shape = RoundedRectWidget().apply { layout(0f, 0f, 12f, 8f) }
        val uniform = Canvas().also(shape::render).commands.single().command.uniforms.single()
        val textures = mutableListOf(texture)
        val uniforms = mutableListOf(uniform)
        val draw = object : DrawCommand(white.pipeline, textures, uniforms) {
            override fun generateVertices(writer: VertexWriter, pose: PoseStack.Pose, alphaMul: Float) =
                white.generateVertices(writer, pose, alphaMul)
        }
        val op = Canvas().apply { submit(draw) }.commands.single()
        textures.clear()
        uniforms.clear()
        assertEquals(listOf(texture), op.command.textures)
        assertEquals(listOf(uniform), op.command.uniforms)
        assertEquals(op.resourceKey, op.copy().resourceKey)
    }

    @Test
    fun `custom container samples live input once per placement without an explicit invalidate`() {
        var offset = 0f
        var draws = 0
        val widget = object : FrameLayoutWidget() {
            override fun renderInternal(context: Canvas) {
                draws++
                context.pose().translate(offset, 0f)
                context.submit(white)
            }
        }
        for (mode in listOf(RenderMode.NORMAL, RenderMode.REFERENCE, RenderMode.NORMAL)) {
            repeat(2) {
                offset += 3f
                val canvas = Canvas(mode).also(widget::render)
                assertEquals(offset, canvas.commands.single().pose.pose().m30())
            }
        }
        assertEquals(6, draws)
    }

    @Test
    fun `pixel center survives a primitive but not a disjoint nested clip`() {
        val primitive = object : PosColorRectDrawCommand(
            Render.RenderPipelines.POS_COLOR, 0.625f, 8f, 1f, 1f, 1f, 1f, emptyList(), emptyList()
        ) {
            override fun localBounds() = LocalBounds(0f, 0f, 0.625f, 8f)
        }
        val viewport = RenderViewport(16, 8, 16f, 8f)
        for (mode in RenderMode.entries) {
            for (nested in listOf(true, false)) {
                val canvas = Canvas(mode)
                canvas.clipRect(0f, 0f, 10.25f, 8f)
                if (nested) canvas.clipRect(10.375f, 0f, 11f, 8f)
                canvas.pose().translate(10.375f, 0f)
                canvas.submit(primitive)
                val batches = BatchProcessor.process(canvas.commands, NoUniforms, mode, viewport)
                try {
                    val visible = batches.flatMap { batch ->
                        val box = viewport.pixels(requireNotNull(batch.scissorArea))
                        val vertices = batch.meshDataList.single().vertexBuffer()
                        val x0 = vertices.getFloat(0)
                        val x1 = vertices.getFloat(32)
                        (box.left until box.right).filter { it + 0.5f >= x0 && it + 0.5f < x1 && 4 in box.top until box.bottom }
                    }
                    assertEquals(if (nested) emptyList() else listOf(10), visible, "$mode nested=$nested")
                } finally {
                    batches.forEach(PendingBatch::close)
                }
            }
        }
    }

    @Test
    fun `R6 bypass and reference round trips cannot revive stale content`() {
        for (mode in RenderMode.entries) {
            var offset = 1f
            val root = object : FrameLayoutWidget() {
                override fun drawLocal(context: Canvas) {
                    context.pose().translate(offset, 0f)
                    context.submit(white)
                }
            }

            fun record(mode: RenderMode) = Canvas(mode).also(root::render).commands.single().pose.pose().m30()
            assertEquals(1f, record(RenderMode.NORMAL))
            root.bypassRenderCache = mode == RenderMode.NORMAL
            offset = 2f
            root.invalidate()
            assertEquals(2f, record(mode))
            root.bypassRenderCache = false
            assertEquals(2f, record(RenderMode.NORMAL))
        }
    }

    @Test
    fun `R16 failed vertex tail does not corrupt earlier or subsequent slices`() {
        val fault = object : DrawCommand(Render.RenderPipelines.POS_COLOR, emptyList(), emptyList()) {
            override fun generateVertices(writer: VertexWriter, pose: PoseStack.Pose, alphaMul: Float) {
                writer.beginVertex()
                writer.putVec3f(123f, 45f, 0f)
                writer.putColor(-1)
                error("vertex")
            }
        }
        for (mode in RenderMode.entries) {
            fun process(vararg items: DrawCommand): List<PendingBatch> {
                val canvas = Canvas(mode)
                items.forEach(canvas::submit)
                return BatchProcessor.process(canvas.commands, NoUniforms, mode)
            }

            val baseline = process(white).single().use { it.bytes() }
            assertEquals(64, baseline.size)
            assertEquals("vertex", assertThrows<IllegalStateException> { process(fault) }.message)
            repeat(2) {
                process(white).single().use {
                    assertEquals(6, it.indexCount)
                    assertArrayEquals(baseline, it.bytes())
                }
            }
            process(white).single().use { previous ->
                assertThrows<IllegalStateException> { process(white, fault) }
                assertArrayEquals(baseline, previous.bytes())
                process(white).single().use { assertArrayEquals(baseline, it.bytes()) }
            }
        }
    }

    @Test
    fun `reference emits one batch per placement without changing the source list`() {
        val canvas = Canvas(RenderMode.REFERENCE)
        repeat(7) {
            canvas.submit(white)
            canvas.pose().translate(18f, 0f)
        }
        val original = canvas.commands.toList()
        val expected = List(7) { it * 18f }
        for (mode in RenderMode.entries) {
            val batches = BatchProcessor.process(canvas.commands, NoUniforms, mode)
            try {
                assertEquals(if (mode == RenderMode.REFERENCE) 7 else 1, batches.size)
                val positions = batches.flatMap { batch ->
                    val buffer = batch.meshDataList.single().vertexBuffer()
                    List(batch.indexCount / 6) { buffer.getFloat(it * 64) }
                }
                assertEquals(expected, positions)
                assertEquals(3, firstDifference(expected, positions.filterIndexed { i, _ -> i != 3 }))
                assertEquals(original, canvas.commands)
            } finally {
                batches.forEach(PendingBatch::close)
            }
        }
    }

    private fun <T> firstDifference(expected: List<T>, actual: List<T>): Int? =
        (0 until maxOf(expected.size, actual.size)).firstOrNull { expected.getOrNull(it) != actual.getOrNull(it) }

    @Test
    fun `overlapping glyphs only group consecutive pages`() {
        for (pages in listOf("ABA", "AAB")) {
            val glyphs = pages.mapIndexed { i, page -> "$page$i" }
            val runs = SubRunBuilder.consecutiveRuns(glyphs, { it.first() }) { it }
            assertEquals(if (pages == "ABA") 3 else 2, runs.size)
            assertNull(firstDifference(glyphs, runs.flatMap { it.second }))
            if (pages == "ABA") {
                val wrong = glyphs.groupBy { it.first() }.values.flatten()
                assertEquals(1, firstDifference(glyphs, wrong))
                assertEquals("B1", glyphs[1])
                assertEquals("A2", wrong[1])
            }
        }
    }

    @Test
    fun `missing slot and double run retain source indices across blur even if text is clipped`() {
        for (clipped in listOf(false, true)) {
            var requests = 0
            val text = object : DrawCommand(Render.RenderPipelines.POS_COLOR, emptyList(), emptyList()),
                ExpandableDrawCommand {
                override fun generateVertices(writer: VertexWriter, pose: PoseStack.Pose, alphaMul: Float) =
                    error("expand")

                override fun expand(pose: PoseStack.Pose, alphaMul: Float, guiScale: Float): List<DrawCommand> {
                    assertEquals(1.25f, guiScale)
                    requests++
                    return listOf(white, white)
                }
            }
            val canvas = Canvas()
            canvas.submit(white)
            val renderer = TestItemRenderer().apply { missing = true }
            val host = ItemHost(renderer)
            UiEnvironment.bind(host).use { canvas.submit(checkNotNull(TestItem("icon").extract())) }
            if (clipped) canvas.enableScissor(ScissorRect.empty())
            canvas.submit(text)
            if (clipped) canvas.disableScissor()
            canvas.registerBlurRegion(BlurRegion(0f, 0f, 8f, 8f, 4f, canvas.commandCounter))
            canvas.submit(white)
            val ready = UiEnvironment.bind(host).use {
                ItemCommandResolver().use { items ->
                    val window = UiSampleWindow(1, 1)
                    val recording = UiRecording(canvas, 1.25f, 1)
                    lateinit var resolved: List<SubmittedCommand>
                    window.record(1, UiSampleWindow.Root("test", "missing", 1, 1, 1)) {
                        resolved = measure(UiSampleWindow.Stage.RESOLVE) { items.prepare(recording) }
                    }
                    assertEquals(1L, window.samples().single().counters["itemSlotMisses"])
                    renderer.missing = false
                    val next = Canvas()
                    next.submit(checkNotNull(TestItem("icon").extract()))
                    assertEquals(1, items.prepare(UiRecording(next, 1.25f, 2)).size)
                    resolved
                }
            }
            val expected = if (clipped) listOf("0.0", "blur", "3.0") else listOf("0.0", "2.0", "2.1", "blur", "3.0")
            for (mode in RenderMode.entries) {
                requests = 0
                val segments = BatchProcessor.prepare(
                    ready,
                    canvas.blurRegions,
                    mode,
                    RenderViewport(100, 50, 80f, 40f),
                    BatchProcessor.PlanningOptions(true)
                )
                val sequence = mutableListOf<String>()
                assertTrue(UiCompositor.execute(segments, true, { batches, above ->
                    assertEquals("blur" in sequence, above)
                    sequence += batches.flatMap { it.ops }.map { "${it.commandIndex}.${it.expansionIndex}" }
                    true
                }, { sequence += "blur" }))
                assertEquals(expected, sequence)
                assertEquals(if (clipped && mode == RenderMode.NORMAL) 0 else 1, requests)
            }
        }
    }
}
