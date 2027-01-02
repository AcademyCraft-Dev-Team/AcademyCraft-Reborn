package org.academy.api.client.gui.frame

import com.mojang.blaze3d.vertex.PoseStack
import org.academy.api.client.gui.command.DrawCommand
import org.academy.api.client.gui.command.ExpandableDrawCommand
import org.academy.api.client.gui.command.FillRectDrawCommand
import org.academy.api.client.gui.frame.UiSampleWindow.Detail
import org.academy.api.client.gui.frame.UiSampleWindow.Stage
import org.academy.api.client.gui.render.*
import org.academy.api.client.gui.text.atlas.GlyphSignal
import org.academy.api.client.gui.text.record.TextBlobRecord
import org.academy.api.client.gui.text.shape.ShapingCache
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class UiSampleWindowTest {
    private val a = UiSampleWindow.Root("screen", "A", 1, 1, 1)
    private val b = a.copy(rootId = "B", extraction = 1)

    @Test
    fun `expansion counts one outcome per lookup and sees glyph changes only after publication`() {
        val window = UiSampleWindow(0, 1)
        val record = TextBlobRecord().apply { fontSize = 33f }
        val pose = PoseStack().last()
        GlyphSignal.clear()
        ShapingCache.clear()
        try {
            window.record(0, a) {
                measure(Stage.RESOLVE) {
                    val first = record.expand(pose, 1f, 1f)
                    GlyphSignal.bump()
                    assertSame(first, record.expand(pose, 1f, 1f))
                    GlyphSignal.beginFrame()
                    assertNotSame(first, record.expand(pose, 1f, 1f))
                    record.expand(pose, 1f, 2f)
                    ShapingCache.clear()
                    record.expand(pose, 1f, 2f)
                }
            }
            val sample = window.samples().single()
            assertEquals(5L, sample.counters["textExpandRequests"])
            for (reason in listOf("Cold", "Hits", "GlyphChanged", "ScaleChanged", "FontChanged")) {
                assertEquals(1L, sample.counters["textExpand$reason"], reason)
            }
            assertEquals(4L, sample.counters["shapeRequests"])
            assertEquals(2L, sample.counters["shapeHits"])
            assertEquals(setOf(Detail.SHAPE, Detail.GLYPHS), sample.details.getValue(Stage.RESOLVE).keys)
        } finally {
            GlyphSignal.clear()
            ShapingCache.clear()
        }
    }

    @Test
    fun `bitmap geometry survives unrelated distance field publication up to the quantized threshold`() {
        val record = TextBlobRecord().apply { fontSize = 16.05f }
        val pose = PoseStack().last()
        GlyphSignal.clear()
        try {
            val small = record.expand(pose, 1f, 2f)
            GlyphSignal.bump()
            GlyphSignal.beginFrame()
            assertSame(small, record.expand(pose, 1f, 2f))
            val large = record.expand(pose, 1f, 2.1f)
            GlyphSignal.bump()
            GlyphSignal.beginFrame()
            assertNotSame(large, record.expand(pose, 1f, 2.1f))
        } finally {
            GlyphSignal.clear()
        }
    }

    @Test
    fun `details are exclusive across nested stages and restore the parent after failure`() {
        var now = 0L
        val recorder = UiSampleWindow.Recorder(null) { now }
        recorder.measure(Stage.LAYOUT) {
            recorder.detail(Detail.MEASURE) {
                now += 5
                recorder.detail(Detail.WRAP) { now += 7 }
                assertThrows<IllegalStateException> {
                    recorder.measure(Stage.RESOLVE) {
                        recorder.detail(Detail.GLYPHS) {
                            now += 11
                            error("abort")
                        }
                    }
                }
                recorder.detail(Detail.SHAPE) { now += 13 }
                now += 2
            }
            now += 3
        }
        recorder.detail(Detail.SHAPE) { now += 17 }
        assertEquals(mapOf(Stage.LAYOUT to 30L, Stage.RESOLVE to 11L), recorder.nanos)
        assertEquals(
            mapOf(Detail.MEASURE to 7L, Detail.WRAP to 7L, Detail.SHAPE to 13L),
            recorder.details[Stage.LAYOUT]
        )
        assertEquals(mapOf(Detail.GLYPHS to 11L), recorder.details[Stage.RESOLVE])
    }

    @Test
    fun `tracing follows a cached node through movement remount and expansion`() = FrameReplay().use { driver ->
        val fill = FillRectDrawCommand(4f, 4f, 1f, 1f, 1f, 1f)
        val pair = object : DrawCommand(fill.pipeline, emptyList(), emptyList()), ExpandableDrawCommand {
            override fun generateVertices(writer: VertexWriter, pose: PoseStack.Pose, alphaMul: Float) = error("expand")
            override fun expand(pose: PoseStack.Pose, alphaMul: Float, guiScale: Float) = listOf(fill, fill)
        }
        var calls = 0
        val node = object : FrameLayoutWidget() {
            override fun drawLocal(context: Canvas) {
                calls++
                context.submit(pair)
            }
        }
        val window = UiSampleWindow(5, 3, traceDraws = true)
        val seen = mutableListOf<DrawOccurrence>()
        driver.a.addChild("old", node)
        for (frame in 5L..7L) {
            if (frame == 6L) node.translationX = 10f
            if (frame == 7L) driver.b.addChild("new", node)
            val root = if (frame == 7L) b else a
            val parent = checkNotNull(node.parent)
            parent.layoutIfDirty(100f, 20f)
            window.record(frame, root) {
                val canvas = Canvas()
                measure(Stage.RECORD) { canvas.drawWidget(parent) }
                val occurrence = checkNotNull(canvas.commands.single().occurrence)
                assertEquals(frame, occurrence.frameId)
                assertEquals(root, occurrence.root)
                assertEquals(0, occurrence.ordinal)
                seen.add(occurrence)
                BatchProcessor.process(canvas.commands, NoUniforms).single().use { batch ->
                    assertEquals(listOf(DrawSource(occurrence, 0, 0), DrawSource(occurrence, 0, 1)), batch.sources)
                }
                canvas.registerBlurRegion(BlurRegion(0f, 0f, 1f, 1f, 1f, 1))
                assertEquals(0L, canvas.blurRegions.single().occurrence?.nodeId)
            }
            if (frame == 6L) assertEquals(1, calls)
        }
        assertEquals(1, seen.map { it.nodeId }.distinct().size)
        assertEquals(listOf("A/old", "A/old", "B/new"), seen.map { it.path })
        assertEquals(seen[0].mountGeneration, seen[1].mountGeneration)
        assertNotEquals(seen[1].mountGeneration, seen[2].mountGeneration)
        assertNull(Canvas().apply { drawWidget(node) }.commands.single().occurrence)
    }

    @Test
    fun `full run preserves both roots skips and first and last frames`() {
        val window = UiSampleWindow(300)
        for (id in 300L..1499L) {
            window.record(id, a) { measure(Stage.INPUT) { count("moves") } }
            window.record(id, b, "hidden")
        }
        val samples = window.samples()
        assertEquals(2400, samples.size)
        assertEquals(300L, samples.first().frameId)
        assertEquals(1499L, samples.last().frameId)
        assertTrue(samples.last().nanos.isEmpty())
        assertEquals("hidden", samples.last().reason)
        val totals = samples.filter { it.root == a }.map { it.nanos.getValue(Stage.INPUT) }.sorted()
        val percentiles = window.percentiles(samples.first().thread)
        assertEquals(mapOf(50 to totals[599], 95 to totals[1139], 99 to totals[1187]), percentiles)
    }

    @Test
    fun `real mesh stages cannot mask missing or repeated samples`() {
        val window = UiSampleWindow(1, 2)
        window.record(1, a) {
            val canvas = Canvas()
            canvas.submit(FillRectDrawCommand(4f, 4f, 1f, 1f, 1f, 1f))
            BatchProcessor.process(canvas.commands, NoUniforms).single().close()
        }
        assertThrows<IllegalStateException> { window.record(1, a, "duplicate") }
        assertThrows<IllegalStateException> { window.samples() }
        assertThrows<IllegalArgumentException> { window.record(2, a) }
        window.record(2, a, "no extraction")
        val first = window.samples().first()
        assertEquals(1L, first.counters["batches"])
        assertEquals(setOf(Stage.RESOLVE, Stage.BATCH), first.nanos.keys)
    }
}
