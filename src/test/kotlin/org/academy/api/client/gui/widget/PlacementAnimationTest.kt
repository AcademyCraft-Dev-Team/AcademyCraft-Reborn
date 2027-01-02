package org.academy.api.client.gui.widget

import org.academy.api.client.gui.animation.ObjectAnimator
import org.academy.api.client.gui.drawable.ColorDrawable
import org.academy.api.client.gui.dsl.fill
import org.academy.api.client.gui.dsl.frame
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.frame.FrameReplay
import org.academy.api.client.gui.frame.UiClock
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.render.RenderMode
import org.academy.api.client.gui.render.ScissorRect
import org.academy.api.client.gui.render.layoutIfDirty
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class PlacementAnimationTest {
    @Test
    fun `reveal clips local and child drawings and reuses both across animation frames`() =
        FrameReplay().use { driver ->
            val panel = driver.a.frame {
                lp { size(80f, 40f) }

                background = ColorDrawable(-1)
                clipChildren = false
                originY = 0f
                translationX = 10f

                fill(-1)
            }
            driver.a.fill(-1)
            driver.a.layoutIfDirty(100f, 40f)
            val before = Canvas().also(driver.a::render).commands
            panel.startPlacementAnimation(
                ObjectAnimator.ofFloat({
                    panel.revealX = it
                    panel.revealY = it
                    panel.alpha = it
                }, 0f, 1f).setDuration(100)
            )
            UiClock.at(0) { UiFrame.onFrame() }
            assertEquals(1, Canvas().also(driver.a::render).commands.size)
            UiClock.at(50_000_000) { UiFrame.onFrame() }
            assertFalse(driver.a.isLayoutDirty)
            for (mode in RenderMode.entries) {
                val canvas = Canvas(mode).also(driver.a::render)
                val commands = canvas.commands
                assertEquals(3, commands.size)
                for (i in 0..1) {
                    assertEquals(ScissorRect(30f, 0f, 40f, 20f), commands[i].scissorRect)
                    if (mode == RenderMode.NORMAL) {
                        assertSame(before[i].command, commands[i].command)
                        assertEquals(0.5f, commands[i].alphaMul)
                    }
                }
                assertEquals(ScissorRect(0f, 0f, 100f, 40f), commands.last().scissorRect)
                assertNull(canvas.currentScissor())
            }
            assertEquals(80f to 40f, panel.width to panel.height)
            assertEquals(ScissorRect(0f, 0f, 100f, 40f), before.first().scissorRect)
            UiClock.at(100_000_000) { UiFrame.onFrame() }
            assertEquals(1f, panel.revealX)
            assertFalse(driver.a.isLayoutDirty)
        }

    @Test
    fun `nested transformed reveals bound new hits without losing captured releases`() {
        val root = FrameLayoutWidget()
        val slider = SeekBarWidget()
        val panel = root.frame {
            lp { size(80f, 20f) }

            clipChildren = false
            revealX = 0.5f
            scaleX = 2f
            translationX = 10f

            addChild("slider", slider)
        }
        root.layoutIfDirty(100f, 20f)
        for (widget in listOf(panel, slider)) {
            assertFalse(widget.isMouseOver(9.99, 5.0))
            assertTrue(widget.isMouseOver(10.0, 5.0))
            assertFalse(widget.isMouseOver(90.0, 5.0))
        }
        slider.originX = 1f
        slider.revealX = 0.5f
        root.dispatchEvent(MouseEvent.createPressEvent(40.0, 5.0, 0))
        assertEquals(0f, slider.progress)
        root.dispatchEvent(MouseEvent.createPressEvent(70.0, 5.0, 0))
        assertEquals(62.5f, slider.progress)
        panel.revealX = 0f
        assertFalse(slider.isMouseOver(70.0, 5.0))
        val release = MouseEvent.createReleaseEvent(70.0, 5.0, 0)
        root.dispatchEvent(release)
        assertTrue(release.isConsumed)
        root.dispatchEvent(MouseEvent.createDragEvent(80.0, 5.0, 0, 10.0, 0.0))
        assertEquals(62.5f, slider.progress)
        assertFalse(root.isLayoutDirty)
    }
}
