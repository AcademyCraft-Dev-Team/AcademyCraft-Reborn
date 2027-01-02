package org.academy.api.client.gui.frame

import org.academy.api.client.gui.command.FillRectDrawCommand
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.render.RenderViewport
import org.academy.api.client.gui.render.UiRecording
import org.academy.api.client.hud.terminal.TerminalCursor
import org.academy.api.client.hud.terminal.TerminalFrame
import org.academy.api.client.hud.terminal.TerminalFrames
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class TerminalFrameTest {
    private fun TerminalFrames.take(width: Int, height: Int): TerminalFrame? {
        var result: TerminalFrame? = null
        consume(width, height) {
            result = it
            true
        }
        return result
    }

    private var cursor = TerminalCursor.fromWindow(400.0, 225.0, 800, 450, 534, 300)
    private var progress = 0f
    private var radius = 8f

    private fun extract(): TerminalFrame {
        val canvas = Canvas(viewport = RenderViewport(1600, 900, 534f, 300f))
        cursor.appendTo(canvas)
        return TerminalFrame(
            1600, 900, 534, 300, cursor, progress, 32f * (1 - progress), radius, UiRecording(canvas, 3f, 1L)
        )
    }

    @Test
    fun `recording freezes draw data and carries frame metadata`() {
        val canvas = Canvas(viewport = RenderViewport(80, 40, 40f, 20f))
        canvas.submit(FillRectDrawCommand(4f, 4f, 1f, 1f, 1f, 1f))
        val recording = UiRecording(
            canvas, 2f, 7L, "screen", "root", 3L, 4L, 5L
        )
        canvas.clear()
        assertEquals(1, recording.commands.size)
        assertEquals(2f, recording.guiScale)
        assertEquals(40f, recording.viewport.logicalWidth)
        assertEquals(20f, recording.viewport.logicalHeight)
        assertEquals(80, recording.viewport.width)
        assertEquals(40, recording.viewport.height)
        assertEquals(7L, recording.frameId)
        assertEquals("screen", recording.surfaceId)
        assertEquals("root", recording.rootId)
        assertEquals(3L, recording.rootGeneration)
        assertEquals(4L, recording.targetGeneration)
        assertEquals(5L, recording.resourceGeneration)
    }

    @Test
    fun `motion between extraction and submission only affects the following terminal frame`() {
        val control = extract()
        val frames = TerminalFrames()
        frames.publish(extract())
        val before = cursor
        cursor = TerminalCursor.fromWindow(600.0, 180.0, 800, 450, 534, 300)
        val drag = cursor.dragFrom(before, 1)
        assertEquals(133.5 to -30.0, drag.dragX to drag.dragY)
        progress = 1f
        radius = 0f

        val first = checkNotNull(frames.take(1600, 900))
        assertNull(frames.take(1600, 900))
        assertEquals(control.viewMatrix(), first.viewMatrix())
        assertEquals(8f, first.blurRadius)
        assertEquals(1600f / 900, first.aspectRatio)
        assertEquals(3f, first.recording.guiScale)
        assertEquals(listOf(265f to 148f, 265.5f to 148.5f), first.cursorPositions())

        frames.publish(extract())
        val next = checkNotNull(frames.take(1600, 900))
        assertEquals(listOf(398.5f to 118f, 399f to 118.5f), next.cursorPositions())
        assertNotEquals(first.viewMatrix(), next.viewMatrix())
        assertEquals(0f, next.viewMatrix().m02(), 1e-6f)
        assertEquals(0f, next.blurRadius)
    }

    @Test
    fun `replacement close and target resize cannot replay stale commands`() {
        val frames = TerminalFrames()
        frames.publish(extract())
        val latest = extract()
        frames.publish(latest)
        assertSame(latest, frames.take(1600, 900))
        frames.publish(extract())
        frames.discard()
        assertNull(frames.take(1600, 900))
        frames.publish(extract())
        assertNull(frames.take(800, 450))
        assertNull(frames.take(1600, 900))
        assertEquals(
            UiFrameAccounting.Snapshot(4, 1, 1, 1, 0, 1),
            frames.accounting()
        )
    }

    @Test
    fun `frame accounting balances a consumed terminal frame`() {
        val frames = TerminalFrames()
        frames.publish(extract())
        assertNotNull(frames.take(1600, 900))
        assertEquals(
            UiFrameAccounting.Snapshot(1, 1, 0, 0, 0, 0),
            frames.accounting()
        )
    }

    @Test
    fun `missing attachments and partial uploads fail once without replay`() {
        val frames = TerminalFrames()
        frames.publish(extract())
        assertFalse(frames.consume(1600, 900) {
            assertEquals(1, frames.accounting().outstanding)
            false
        })
        frames.publish(extract())
        assertThrows<IllegalStateException> {
            frames.consume(1600, 900) { error("upload") }
        }
        assertFalse(frames.consume(1600, 900) { error("replay") })
        frames.publish(extract())
        assertTrue(frames.consume(1600, 900) { true })
        assertEquals(UiFrameAccounting.Snapshot(3, 1, 0, 0, 2, 0), frames.accounting())
    }

    private fun TerminalFrame.cursorPositions() =
        recording.commands.map { it.pose.pose().m30() to it.pose.pose().m31() }
}
