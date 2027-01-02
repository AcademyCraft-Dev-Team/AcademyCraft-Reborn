package org.academy.api.client.gui.frame

import org.academy.api.client.gui.drawable.ColorDrawable
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.render.*
import org.academy.api.client.gui.screen.RenderRoot
import org.academy.api.client.gui.screen.ScreenFrames
import org.academy.api.client.gui.screen.ScreenPointer
import org.academy.api.client.gui.widget.EmptyWidget
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ScreenExtractionTest {
    private class View {
        val pixels = IntArray(64 * 32)

        fun draw(recording: UiRecording): UploadResult {
            pixels.fill(0)
            val canvas = Canvas().apply { commands.addAll(recording.commands) }
            for (quad in canvas.quads()) {
                val vertices = ByteBuffer.wrap(quad).order(ByteOrder.nativeOrder())
                val color = (quad[12].toInt() and 255 shl 16) or (quad[13].toInt() and 255 shl 8)
                for (y in vertices.getFloat(4).toInt() until vertices.getFloat(36).toInt()) {
                    pixels.fill(color, 64 * y + vertices.getFloat(0).toInt(), 64 * y + vertices.getFloat(32).toInt())
                }
            }
            return UploadResult.CONSUMED
        }
    }

    private class Extraction {
        val log = mutableListOf<String>()
        val slots = mutableMapOf<String, ScreenFrames>()
        val references = linkedMapOf<String, View>()
        val outstanding get() = slots.values.sumOf { it.snapshot().outstanding }

        fun layer(name: String, root: FrameLayoutWidget, output: View?, cancelled: Boolean = false) {
            log.add("pre $name")
            val slot = ScreenFrames()
            slots[name] = slot
            root.layoutIfDirty(64f, 32f)
            val canvas = Canvas(viewport = RenderViewport(64, 32, 64f, 32f)).also(root::render)
            val packet = UiRecording(canvas, 1f, 1L)
            slot.publish(packet)
            if (!cancelled) slot.reference(packet) {
                references[name] = output ?: return@reference false
                log.add("ref $name")
                true
            }
            slot.discard(packet)
            log.add("post $name")
        }

        fun submit() {
            for ((name, view) in references) {
                slots.getValue(name).submit {
                    log.add("draw $name")
                    view.draw(it)
                }
            }
        }

        fun sample(): List<Int> {
            val pixels = IntArray(64 * 32)
            for ((name, view) in references) {
                log.add("sample $name")
                view.pixels.forEachIndexed { i, pixel -> if (pixel != 0) pixels[i] = pixel }
            }
            references.clear()
            return listOf(pixels[16 * 64 + 16], pixels[16 * 64 + 48])
        }
    }

    private val left = FrameLayoutWidget().apply {
        addChild("left", FrameLayoutWidget().apply {
            lp { size(32f, 32f) }

            background = ColorDrawable(0xffff0000.toInt())
        })
    }
    private val right = FrameLayoutWidget().apply {
        addChild("right", FrameLayoutWidget().apply {
            lp { size(32f, 32f); marginLeft(32f) }

            background = ColorDrawable(0xff00ff00.toInt())
        })
    }

    @Test
    fun `background cancels the captured press and returning to the foreground refreshes hover once`() {
        val screen = object : RenderRoot {
            override val root = FrameLayoutWidget()
            override var rootGeneration = 1L
            var cancellations = 0

            override fun cancelScreenPointer() {
                cancellations++
                super.cancelScreenPointer()
            }
        }
        val hit = EmptyWidget().apply {
            lp { size(32f, 32f) }
            isClickable = true
        }
        screen.root.addChild("hit", hit)
        screen.root.layoutIfDirty(64f, 32f)
        val pointer = ScreenPointer(screen)
        fun foreground(x: Double) {
            assertTrue(pointer.update(true))
            screen.root.dispatchEvent(MouseEvent.createMoveEvent(x, 16.0))
            assertFalse(pointer.update(true))
        }

        foreground(16.0)
        screen.root.dispatchEvent(MouseEvent.createPressEvent(16.0, 16.0, 0))
        assertTrue(hit.isHovered && hit.isPressed)
        repeat(3) { assertFalse(pointer.update(false)) }
        assertEquals(1, screen.cancellations)
        assertFalse(hit.isHovered || hit.isPressed)
        foreground(48.0)
        assertFalse(hit.isHovered || hit.isPressed)
        assertFalse(pointer.update(false))
        foreground(16.0)
        assertTrue(hit.isHovered)
        assertFalse(hit.isPressed)
        val release = MouseEvent.createReleaseEvent(16.0, 16.0, 0)
        screen.root.dispatchEvent(release)
        assertTrue(release.isConsumed)
        screen.root.dispatchEvent(MouseEvent.createPressEvent(16.0, 16.0, 0))
        assertTrue(hit.isPressed)
        screen.root.dispatchEvent(MouseEvent.createReleaseEvent(16.0, 16.0, 0))
        assertFalse(hit.isPressed)
        screen.rootGeneration++
        foreground(48.0)
        assertFalse(hit.isHovered)
    }

    @Test
    fun `two referenced layers survive until last sample and detect an aliased output`() {
        for (alias in listOf(false, true)) {
            val frame = Extraction()
            val a = View()
            frame.layer("A", left, a)
            frame.layer("B", right, if (alias) a else View())
            assertEquals(2, frame.outstanding)
            frame.submit()
            assertEquals(0, frame.outstanding)
            assertEquals(2, frame.references.size)
            val colors = frame.sample()
            assertEquals(listOf(if (alias) 0 else 0xff0000, 0x00ff00), colors)
            assertEquals(0, frame.references.size)
            assertEquals(
                listOf(
                    "pre A",
                    "ref A",
                    "post A",
                    "pre B",
                    "ref B",
                    "post B",
                    "draw A",
                    "draw B",
                    "sample A",
                    "sample B"
                ), frame.log
            )
        }
    }

    @Test
    fun `cancellation unavailable output overlay and pop leave no stale layer`() {
        val view = View()
        for (top in listOf("cancel", "missing", "vanilla", "overlay", "pop")) {
            val frame = Extraction()
            if (top != "overlay") frame.layer("A", left, view)
            if (top == "cancel") frame.layer("B", right, View(), cancelled = true)
            if (top == "missing") frame.layer("B", right, null)
            frame.submit()
            assertEquals(listOf(if (top == "overlay") 0 else 0xff0000, 0), frame.sample())
            assertEquals(0, frame.outstanding)
            if (top == "cancel" || top == "missing") {
                assertEquals(1, frame.slots.getValue("B").snapshot().discarded)
                assertFalse("draw B" in frame.log)
            }
        }
    }

    @Test
    fun `same root keeps a referenced extraction when a later one is unreferenced`() {
        val layer = ScreenFrames()
        fun publish() = UiRecording(Canvas(), 1f, 1L).also(layer::publish)
        val first = publish()
        assertTrue(layer.reference(first) { true })
        layer.discard(first)
        layer.discard(publish())
        assertFalse(layer.reference(publish()) { false })
        assertThrows<IllegalStateException> { layer.reference(publish()) { error("innerBlit") } }
        assertEquals(1, layer.snapshot().outstanding)
        layer.submit {
            assertSame(first, it)
            UploadResult.CONSUMED
        }
        layer.submit { error("duplicate submission") }
        assertEquals(UiFrameAccounting.Snapshot(4, 1, 0, 0, 1, 2), layer.snapshot())
    }

    @Test
    fun `replacement invalidation and interrupted extraction settle each packet once`() {
        val layer = ScreenFrames()
        fun publish() = UiRecording(Canvas(), 1f, 1L).also(layer::publish)
        val old = publish()
        val current = publish()
        assertFalse(layer.reference(old) { error("superseded") })
        layer.discard(old)
        assertTrue(layer.reference(current) { true })
        val stale = publish()
        layer.invalidatePending()
        assertFalse(layer.reference(stale) { error("invalidated") })
        assertTrue(layer.reference(publish()) { true })
        publish()
        layer.finishFrame()
        layer.finishFrame()
        layer.submit { error("previous frame") }
        assertEquals(UiFrameAccounting.Snapshot(5, 0, 2, 2, 0, 1), layer.snapshot())
    }

    @Test
    fun `sampling confirms only live uploads and settles interrupted or failed layers once`() {
        val first = ScreenFrames()
        val other = ScreenFrames()
        val draws = mutableListOf<Long>()
        var clears = 0
        fun upload(layer: ScreenFrames, frame: Long) {
            val packet = UiRecording(Canvas(), 1f, frame, rootGeneration = 3)
            layer.publish(packet)
            assertTrue(layer.reference(packet) { true })
            layer.upload { UploadResult.CONSUMED }
            assertEquals(1, layer.snapshot().outstanding)
        }
        for (frame in 7L..11L) {
            upload(first, frame)
            upload(other, frame)
            if (frame == 8L) first.invalidatePending()
            if (frame == 9L) first.finishFrame()
            fun sample() = first.beforeSampling({ it.rootGeneration == 3L && frame !in listOf(7L, 10L) }) {
                clears++
                if (frame == 10L) error("clear")
            }
            if (frame == 10L) assertThrows<IllegalStateException> { sample() } else sample()
            first.beforeSampling({ error("duplicate") }) { error("duplicate clear") }
            other.beforeSampling({ draws += it.frameId; true }) { error("sibling") }
            first.finishFrame()
            other.finishFrame()
        }
        assertEquals(3, clears)
        assertEquals((7L..11L).toList(), draws)
        assertEquals(UiFrameAccounting.Snapshot(5, 1, 0, 3, 1, 0), first.snapshot())
        assertEquals(UiFrameAccounting.Snapshot(5, 5, 0, 0, 0, 0), other.snapshot())
    }
}
