package org.academy.desktop.platform

import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.layout.MeasureSpec
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.render.ScissorRect
import org.academy.api.client.gui.text.record.TextBlobRecord
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.SeekBarWidget
import org.academy.api.client.gui.widget.TextWidget
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.nio.file.Path

class DesktopUiSessionTest {
    private class App(val frame: FrameLayoutWidget = FrameLayoutWidget()) : EditorApp {
        override var title = "Desktop"
        val sizes = mutableListOf<Pair<Int, Int>>()

        override fun createRoot() = frame

        override fun onResize(guiScaledWidth: Int, guiScaledHeight: Int) {
            sizes.add(guiScaledWidth to guiScaledHeight)
            frame.measure(
                MeasureSpec(MeasureSpec.Mode.EXACTLY, guiScaledWidth.toFloat()),
                MeasureSpec(MeasureSpec.Mode.EXACTLY, guiScaledHeight.toFloat())
            )
            frame.layout(0f, 0f, guiScaledWidth.toFloat(), guiScaledHeight.toFloat())
        }
    }

    @Test
    fun `a failed mount detaches the root and children already attached`() {
        val app = App()
        val child = FrameLayoutWidget()
        val failure = IllegalStateException("attach")
        child.addOnAttach { throw failure }
        app.frame.addChild("child", child)
        val environment = DesktopEnvironment(Path.of(".."), 800, 450)
        val thrown = assertThrows(IllegalStateException::class.java) { DesktopUiSession(app, environment) }
        assertSame(failure, thrown)
        assertFalse(app.frame.isAttached() || child.isAttached())
    }

    private class Slider : SeekBarWidget() {
        val drags = mutableListOf<Pair<Double, Double>>()
        val releases = mutableListOf<Pair<Double, Double>>()
        val tracking get() = isDragging

        override fun onMouseDragged(event: MouseEvent) {
            drags.add(event.dragX to event.dragY)
            super.onMouseDragged(event)
        }

        override fun onMouseReleased(event: MouseEvent) {
            releases.add(event.x to event.y)
            super.onMouseReleased(event)
        }
    }

    private fun withSlider(action: (DesktopUiSession, Slider) -> Unit) {
        val previous = UiEnvironment.get()
        val environment = DesktopEnvironment(Path.of(".."), 800, 450, 1.25f)
        UiEnvironment.set(environment)
        try {
            val slider = Slider()
            val panel = FrameLayoutWidget().apply {
                layoutParams = FrameLayoutWidget.LayoutParams().size(100f, 20f).margin(600f, 350f, 0f, 0f)
                clipChildren = true
                addChild("bar", slider)
                addChild("label", TextWidget("UI").apply { isEnabled = false })
            }
            val app = App()
            app.frame.addChild("panel", panel)
            DesktopUiSession(app, environment).use { session ->
                session.resize(800, 450, 1600, 900)
                assertTrue(session.applyResize())
                assertEquals(1.25f, environment.guiScale)
                assertEquals(listOf(1280 to 720), app.sizes)
                action(session, slider)
            }
            assertFalse(slider.isAttached())
        } finally {
            UiEnvironment.set(previous)
        }
    }

    @Test
    fun `explicit fractional scale aligns the first press drag and clipped drawing`() = withSlider { session, bar ->
        session.button(400.0, 225.0, 1, true)
        assertEquals(640.0 to 360.0, session.mouseX to session.mouseY)
        assertEquals(40f, bar.progress)
        session.move(405.0, 220.0)
        assertEquals(648.0 to 352.0, session.mouseX to session.mouseY)
        assertEquals(listOf(8.0 to -8.0), bar.drags)
        assertEquals(48f, bar.progress)
        session.button(405.0, 220.0, 1, false)
        session.button(406.0, 221.0, 1, false)
        assertEquals(listOf(648.0 to 352.0), bar.releases)
        assertFalse(bar.tracking)
        val canvas = Canvas()
        session.root.render(canvas)
        assertTrue(canvas.commands.any { it.command is TextBlobRecord })
        assertTrue(canvas.commands.all { it.scissorRect == ScissorRect(600f, 350f, 100f, 20f) })
        val pose = canvas.commands.first().pose.pose()
        assertEquals(600f to 350f, pose.m30() to pose.m31())
    }

    @Test
    fun `focus loss and display changes cancel without synthesizing a release`() = withSlider { session, bar ->
        session.button(400.0, 225.0, 1, true)
        session.focus(false)
        assertFalse(bar.tracking)
        session.focus(true)
        session.move(405.0, 220.0)
        assertEquals(40f, bar.progress)
        session.button(405.0, 220.0, 1, true)
        session.resize(800, 450, 0, 900)
        assertFalse(session.drawable)
        assertFalse(bar.tracking)
        session.button(400.0, 225.0, 1, true)
        session.resize(800, 0, 1600, 900)
        assertFalse(session.applyResize())
        session.resize(1600, 450, 1600, 900)
        session.applyResize()
        session.move(800.0, 225.0)
        session.button(800.0, 225.0, 1, false)
        assertEquals(48f, bar.progress)
        assertTrue(bar.releases.isEmpty())
        session.button(800.0, 225.0, 1, true)
        session.move(805.0, 220.0)
        assertEquals(listOf(4.0 to -8.0), bar.drags)
        session.resize(800, 450, 1600, 900)
        assertFalse(bar.tracking)
    }

    @Test
    fun `empty root auto scales and coalesces size notifications`() {
        val app = App()
        val environment = DesktopEnvironment(Path.of(".."), 800, 450)
        val session = DesktopUiSession(app, environment)
        session.use {
            session.resize(800, 450, 1600, 900)
            session.resize(800, 450, 1600, 900)
            assertTrue(session.applyResize())
            assertFalse(session.applyResize())
            assertEquals(1600f / 720f, environment.guiScale)
            assertEquals(listOf(720 to 405), app.sizes)
            val canvas = Canvas()
            session.root.render(canvas)
            assertTrue(canvas.commands.isEmpty())
        }
        session.close()
        assertFalse(app.frame.isAttached())
    }

    @Test
    fun `pointer and drag use the integer projection even for fractional viewport extents`() {
        val app = App()
        val environment = DesktopEnvironment(Path.of(".."), 801, 451, 1.25f)
        DesktopUiSession(app, environment).use { session ->
            session.resize(801, 451, 1602, 902)
            assertTrue(session.applyResize())
            assertEquals(listOf(1281 to 721), app.sizes)
            session.button(400.5, 225.5, 1, true)
            assertEquals(640.5 to 360.5, session.mouseX to session.mouseY)
            session.move(801.0, 451.0)
            assertEquals(1281.0 to 721.0, session.mouseX to session.mouseY)
        }
    }
}
