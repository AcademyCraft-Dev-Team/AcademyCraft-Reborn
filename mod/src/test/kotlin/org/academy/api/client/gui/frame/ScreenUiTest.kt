package org.academy.api.client.gui.frame

import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.input.MouseButtonInfo
import org.academy.api.client.gui.event.CharTypedEvent
import org.academy.api.client.gui.event.InputEvent
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.render.layoutIfDirty
import org.academy.api.client.gui.screen.ScreenUi
import org.academy.api.client.gui.screen.ScreenUiHost
import org.academy.api.client.gui.screen.acceptsGeneration
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.academy.api.client.gui.event.KeyEvent as UiKeyEvent

class ScreenUiTest {
    private val host = object : ScreenUiHost {
        override val screenUi = ScreenUi()
    }
    private val ui = host.screenUi
    private val press = MouseButtonEvent(4.0, 5.0, MouseButtonInfo(0, 0))

    private class Hit : FrameLayoutWidget() {
        val events = mutableListOf<InputEvent>()

        init {
            isClickable = true
        }

        override fun dispatchEvent(event: InputEvent) {
            events += event
            super.dispatchEvent(event)
            if (event is UiKeyEvent || event is CharTypedEvent) event.consume()
        }
    }

    private fun build(): Hit {
        val hit = Hit()
        ui.rebuild { addChild("hit", hit) }
        host.root.layoutIfDirty(16f, 16f)
        return hit
    }

    @Test
    fun `only the attached generation can register and submit an extracted layer`() {
        assertFalse(host.acceptsGeneration(0L))
        build()
        val recorded = host.rootGeneration
        assertTrue(host.acceptsGeneration(recorded))
        build()
        assertFalse(host.acceptsGeneration(recorded))
        val replacement = host.rootGeneration
        assertTrue(host.acceptsGeneration(replacement))
        ui.detach()
        assertFalse(host.acceptsGeneration(replacement))
    }

    @Test
    fun `a vanilla press retains its drag and release when crossing the UI`() {
        val hit = build()
        val outside = MouseButtonEvent(24.0, 5.0, press.buttonInfo())
        assertFalse(ui.mouseClicked(outside))
        hit.events.clear()
        assertFalse(ui.mouseDragged(press, -20.0, 0.0))
        assertFalse(ui.mouseReleased(press))
        assertTrue(hit.events.isEmpty())
        assertTrue(ui.mouseClicked(press))
        assertTrue(ui.mouseDragged(outside, 20.0, 0.0))
        assertEquals(20.0, (hit.events.last() as MouseEvent).dragX)
        assertTrue(ui.mouseReleased(outside))
        assertFalse(hit.isPressed)
        ui.detach()
    }

    @Test
    fun `rebuilding cancels a held gesture and never forwards its tail to replacement widgets`() {
        val old = build()
        ui.mouseMoved(4.0, 5.0)
        assertTrue(ui.mouseClicked(press))
        assertTrue(old.isPressed && old.isHovered)
        val replacement = build()
        assertEquals(2L, host.rootGeneration)
        assertFalse(old.isAttached() || old.isPressed || old.isHovered)
        assertTrue(ui.mouseDragged(press, 3.0, 2.0))
        assertTrue(ui.mouseReleased(press))
        assertTrue(replacement.events.isEmpty())
        assertTrue(ui.mouseClicked(press))
        assertTrue(replacement.isPressed)
        repeat(2) { ui.detach() }
        assertFalse(replacement.isPressed || replacement.isAttached() || host.root.isAttached())
        assertFalse(ui.mouseClicked(press))
        assertFalse(ui.mouseReleased(press))
        assertTrue(build().isAttached())
        assertEquals(3L, host.rootGeneration)
        ui.detach()
    }

    @Test
    fun `keyboard and character forwarding stops at removal`() {
        val hit = build()
        val key = KeyEvent(31, 49, 2, false)
        assertTrue(ui.keyPressed(key))
        assertTrue(ui.keyReleased(key))
        assertTrue(ui.charTyped(CharacterEvent(0x1f31f)))
        assertEquals(listOf("KEY_PRESSED", "KEY_RELEASED", "CHAR_TYPED"), hit.events.map { it.type.name })
        assertEquals(
            listOf(31, 49, 2),
            (hit.events.first() as UiKeyEvent).let { listOf(it.keyCode, it.scanCode, it.modifiers) })
        assertEquals(0x1f31f, (hit.events.last() as CharTypedEvent).codePoint)
        ui.detach()
        assertFalse(ui.keyPressed(key))
        assertFalse(ui.charTyped(CharacterEvent(65)))
        assertEquals(3, hit.events.size)
    }

    @Test
    fun `failed rebuild detaches partial children and permits a fresh init`() {
        val old = build()
        val partial = Hit()
        var cleanups = 0
        partial.addOnDetach { cleanups++ }
        val failure = assertThrows<IllegalStateException> {
            ui.rebuild {
                addChild("partial", partial)
                error("build")
            }
        }
        assertEquals("build", failure.message)
        assertFalse(old.isAttached() || partial.isAttached() || host.root.isAttached())
        assertTrue(host.root.children.isEmpty())
        assertEquals(1, cleanups)
        assertTrue(build().isAttached())
        ui.detach()
    }

    @Test
    fun `failed cleanup of the old page leaves no extractable root or orphaned children`() {
        val old = build()
        val other = Hit()
        host.root.addChild("other", other)
        old.addOnDetach { error("old") }
        val recorded = host.rootGeneration
        val failure = assertThrows<IllegalStateException> { build() }
        assertEquals("old", failure.message)
        assertFalse(host.acceptsGeneration(recorded))
        assertFalse(host.acceptsGeneration(host.rootGeneration))
        assertFalse(old.isAttached() || other.isAttached())
        assertNull(old.parent)
        assertNull(other.parent)
        assertTrue(host.root.children.isEmpty())
        assertTrue(build().isAttached())
        ui.detach()
    }

    @Test
    fun `replacement with a throwing old child never leaves a detached entry in the tree`() {
        val old = build()
        val fresh = Hit()
        old.addOnDetach { error("old") }
        assertThrows<IllegalStateException> { host.root.replaceChild("hit", fresh) }
        assertTrue(host.root.children.isEmpty())
        assertNull(old.parent)
        assertNull(fresh.parent)
        assertTrue(host.root.isLayoutDirty)
        host.root.addChild("hit", fresh)
        assertTrue(fresh.isAttached())
        ui.detach()
    }
}
