package org.academy.api.client.gui.render

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.renderpearl.api.pipeline.ColorTargetState
import org.academy.api.client.gui.command.DrawCommand
import org.academy.api.client.gui.command.FillRectDrawCommand
import org.academy.api.client.render.Render.RenderPipelines
import org.academy.api.client.render.post.BackdropBlur
import org.academy.api.client.render.post.BackdropBlurEngine.Pyramid
import org.joml.Vector4f
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class BackdropReplayTest {
    private val viewport = RenderViewport(16, 12, 8f, 6f)
    private val color = FillRectDrawCommand(8f, 6f, 1f, 0f, 0f, 0.5f)

    private fun plan(canvas: Canvas, regions: List<BlurRegion>) = BatchProcessor.prepare(
        canvas.commands, regions, canvas.mode, viewport, BatchProcessor.PlanningOptions()
    )

    @Test
    fun `backdrop only frames preserve existing targets but never capture cleared ones`() {
        val region = BlurRegion(0f, 0f, 8f, 6f, 3f)
        val regions = listOf(region.copy(radius = 0f), region.copy(x = -10f), region, region.copy(width = 0f))
        for (clear in listOf(true, false)) {
            val log = mutableListOf<String>()
            assertTrue(UiCompositor.execute(plan(Canvas(), regions), clear, { _, _ -> error("no draws") }, {
                assertEquals(listOf(region), it)
                log += "capture"
            }, viewport) { log += "clear" })
            assertEquals(listOf(if (clear) "clear" else "capture"), log)
        }
    }

    @Test
    fun `empty batches do not create a background or suppress a later version`() {
        val canvas = Canvas().apply {
            enableScissor(ScissorRect.empty())
            submit(color)
            disableScissor()
            submit(color)
            submit(color)
        }
        val region = BlurRegion(0f, 0f, 8f, 6f, 3f)
        val segments = plan(canvas, (0..3).map { region.copy(commandIndex = it) })
        val log = mutableListOf<String>()
        assertTrue(UiCompositor.execute(segments, true, { batches, overlay ->
            log += "draw ${batches.single().ops.single().commandIndex} $overlay"
            true
        }, {
            log += "capture ${it.single().commandIndex}"
        }, viewport) { log += "clear" })
        assertEquals(listOf("clear", "draw 1 false", "capture 2", "draw 2 true", "capture 3"), log)
        assertFalse(UiCompositor.execute(segments, true, { _, _ -> false }, { error("failed draw") }))
    }

    @Test
    fun `one snapshot feeds two ordered replacements then the next snapshot sees the foreground`() {
        for (reuse in listOf(false, true, false)) checkOverlappingRegions(reuse)
    }

    private fun checkOverlappingRegions(reuse: Boolean) {
        val canvas = Canvas().apply {
            submit(color)
            submit(color)
        }
        val first = BlurRegion(0f, 0f, 8f, 6f, 1f, 1)
        val second = first.copy(radius = 3f)
        val third = first.copy(commandIndex = 2)
        val segments = plan(canvas, listOf(first, third, second))
        val snapshots = mutableListOf<Vector4f>()
        val captures = mutableListOf<Float>()
        val writes = mutableListOf<Vector4f>()
        val destination = Vector4f()
        val previousOnly = Vector4f()
        val pyramid = Pyramid<Int>({ i, _ -> i }, {})
        assertTrue(UiCompositor.execute(segments, true, { batches, _ ->
            if (batches.single().ops.single().commandIndex == 0) {
                destination.set(0.5f, 0f, 0f, 0.5f)
                previousOnly.set(destination)
            } else {
                destination.mul(0.5f).add(0f, 0.5f, 0f, 0.5f)
            }
            true
        }, { group ->
            val source = Vector4f(destination)
            snapshots += source
            UiCompositor.replayRegions(group, reuse, { radius ->
                captures.add(radius)
                pyramid.capture(16, 12, radius, 2f, true) { true }
            }, { region, useOriginal ->
                val span = pyramid.readySpan(region.radius).orElseThrow()
                val filtered = Vector4f(source).div((1 shl span.lo()).toFloat())
                if (useOriginal) destination.set(source)
                destination.lerp(filtered, 0.5f)
                previousOnly.lerp(filtered, if (region == first) 0.5f else 0f)
                writes += Vector4f(destination)
                true
            })
        }, viewport))
        assertEquals(if (reuse) listOf(3f, 1f) else listOf(1f, 3f, 1f), captures)
        assertEquals(listOf(Vector4f(0.5f, 0f, 0f, 0.5f), Vector4f(0.125f, 0.5f, 0f, 0.625f)), snapshots)
        assertEquals(
            listOf(
                Vector4f(0.375f, 0f, 0f, 0.375f), Vector4f(0.25f, 0f, 0f, 0.25f),
                Vector4f(0.09375f, 0.375f, 0f, 0.46875f)
            ),
            writes
        )
        assertEquals(writes.first(), previousOnly)
    }

    @Test
    fun `fractional clipping changes the write box without moving feather edges`() {
        val scaled = RenderViewport(20, 15, 16f, 12f)
        val original = BlurRegion(-2f, -1f, 16f, 12f, 7f)
        val canvas = Canvas(viewport = scaled).apply {
            enableScissor(ScissorRect(0.75f, 2.25f, 10f, 6f))
            registerBlurRegion(original)
            enableScissor(ScissorRect(10.125f, 1f, 1f, 9f))
            registerBlurRegion(original)
            enableScissor(ScissorRect(11f, 1f, 1f, 9f))
            registerBlurRegion(original)
        }
        assertEquals(listOf(original.bounds, original.bounds), canvas.blurRegions.map { it.bounds })
        assertEquals(
            listOf(PixelBox(0, 2, 14, 11), PixelBox(12, 2, 14, 11)),
            canvas.blurRegions.map { it.writeBox(scaled) }
        )
    }

    @Test
    fun `opening and closing only allocate missing levels and write the current prefix`() {
        val allocated = mutableListOf<BackdropBlur.Size>()
        val released = mutableListOf<Int>()
        val pyramid = Pyramid<Int>({ index, size -> allocated.add(size); index }, released::add)
        repeat(2) { round ->
            val allocations = mutableListOf<Int>()
            val passes = mutableListOf<Int>()
            val levels = mutableListOf<Int>()
            val capacity = mutableListOf<Int>()
            for (radius in listOf(0f, 1f, 3f, 7f, 8f, 3f, 0f)) {
                val before = allocated.size
                val written = mutableListOf<Int>()
                pyramid.capture(32, 16, radius, 2f, true) { written.add(it) }
                assertEquals((0 until pyramid.activeLevels()).toList(), written)
                levels.add(written.size)
                capacity.add(pyramid.capacity())
                allocations.add(allocated.size - before)
                val fill = pyramid.readySpan(radius).isPresent
                assertEquals(radius > 0f, fill)
                val filterPasses = written.count { it > 0 } * 2
                passes.add(written.count { it == 0 } + filterPasses + if (fill) 1 else 0)
            }
            assertEquals(listOf(0, 2, 3, 4, 5, 3, 0), levels)
            assertEquals(listOf(0, 4, 6, 8, 10, 6, 0), passes)
            assertEquals(if (round == 0) listOf(0, 2, 1, 1, 1, 0, 0) else List(7) { 0 }, allocations)
            assertEquals(if (round == 0) listOf(0, 2, 3, 4, 5, 5, 5) else List(7) { 5 }, capacity)
        }
        assertEquals(BackdropBlur.pyramidSize(32, 16, 5), allocated)
        assertTrue(released.isEmpty())
        pyramid.capture(64, 32, 1f, 2f, true) { true }
        assertEquals((0..4).toList(), released)
        assertEquals(2, pyramid.capacity())
        pyramid.capture(64, 32, 1f, 2f, false) { true }
        assertEquals(listOf(0, 1, 2, 3, 4, 0, 1), released)
    }

    @Test
    fun `missing intermediate level rejects its dependents and leaves later draws intact`() {
        val pyramid = Pyramid<Int>({ index, _ -> index }, {})
        pyramid.capture(16, 12, 8f, 2f, true) { true }
        val canvas = Canvas().apply { submit(color); submit(color) }
        val region = BlurRegion(0f, 0f, 8f, 6f, 8f, 1)
        val segments = plan(canvas, listOf(region, region.copy(radius = 3f)))
        val log = mutableListOf<String>()
        assertTrue(UiCompositor.execute(segments, true, { batches, _ ->
            log += "draw ${batches.single().ops.single().commandIndex}"
            true
        }, { group ->
            UiCompositor.replayRegions(group, true, { radius ->
                pyramid.capture(16, 12, radius, 2f, true) {
                    log += "write $it"
                    it != 3
                }
            }, { item, first ->
                assertTrue(first)
                val ready = pyramid.readySpan(item.radius).isPresent
                if (ready) log += "fill ${item.radius}"
                ready
            })
        }, viewport))
        assertEquals(listOf("draw 0", "write 0", "write 1", "write 2", "write 3", "fill 3.0", "draw 1"), log)
        assertEquals(5, pyramid.capacity())
        assertEquals(3, pyramid.activeLevels())
        pyramid.capture(16, 12, 8f, 2f, true) { false }
        assertTrue(pyramid.readySpan(1f).isEmpty)
        pyramid.capture(16, 12, 8f, 2f, true) { true }
        assertTrue(pyramid.readySpan(8f).isPresent)
        pyramid.capture(16, 12, 3f, 2f, true) { true }
        assertTrue(pyramid.readySpan(8f).isEmpty)
    }

    @Test
    fun `only source over foreground can bypass the overlay and UI passes replace RGBA`() {
        for (pipeline in listOf(RenderPipelines.UI_GAUSSIAN_BLUR, RenderPipelines.BACKDROP_SAMPLE)) {
            assertEquals(ColorTargetState.DEFAULT, pipeline.colorTargetStates.single())
        }
        assertTrue(RenderPipelines.GAUSSIAN_BLUR.colorTargetStates.single()!!.blendFunction().isPresent)
        val opaque = object : DrawCommand(RenderPipelines.IMAGE_OPAQUE, emptyList(), emptyList()) {
            override fun generateVertices(writer: VertexWriter, pose: PoseStack.Pose, alphaMul: Float) = error("plan")
        }
        for (direct in listOf(false, true, false)) {
            val canvas = Canvas().apply { submit(color); submit(color); submit(opaque) }
            val region = BlurRegion(0f, 0f, 8f, 6f, 3f, 1)
            val segments = plan(canvas, listOf(region, region.copy(commandIndex = 2)))
            val overlays = mutableListOf<Boolean>()
            assertTrue(
                UiCompositor.execute(
                    segments,
                    true,
                    { _, overlay -> overlays.add(overlay) },
                    {},
                    viewport,
                    direct
                )
            )
            assertEquals(listOf(false, !direct, true), overlays)
        }
    }
}
