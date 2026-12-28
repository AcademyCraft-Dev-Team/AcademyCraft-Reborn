package org.academy.api.client.gui.screen

import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import org.academy.api.client.input.CharacterEvent
import org.academy.api.client.input.KeyEvent
import org.academy.api.client.gui.event.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.academy.api.client.gui.event.CharTypedEvent
import org.academy.api.client.gui.event.EventType
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.imgui.ImGuiUtilApi
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.event.KeyEvent as GuiKeyEvent

abstract class UiScreen protected constructor(title: Component) : Screen(title), RenderRoot {
    private val screenInput = ScreenInput()
    override val root: FrameLayoutWidget = FrameLayoutWidget()

    override fun init() {
        ImGuiUtilApi.clearEventsQueue()

        root.apply {
            name = "root"
            clearChildren()

            onInit()

            if (!isAttached()) dispatchAttached()
        }
    }

    protected abstract fun onInit()

    override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, a: Float) {
        renderBackground(graphics, mouseX, mouseY, a)
        ScreenDispatcher.draw(graphics)
    }

    override fun renderBackground(graphics: GuiGraphics, mouseX: Int, mouseY: Int, a: Float) {
        renderBlurredBackground(a)
        renderTransparentBackground(graphics)
    }

    override fun removed() {
        super.removed()
        root.apply {
            if (isAttached()) dispatchDetached()
        }
    }

    override fun mouseClicked(x: Double, y: Double, button: Int): Boolean {
        val event = MouseButtonEvent(x, y, button)
        return mouseClicked(event, screenInput.isDoubleClick(event))
    }

    override fun mouseReleased(x: Double, y: Double, button: Int): Boolean =
        mouseReleased(MouseButtonEvent(x, y, button))

    override fun mouseDragged(x: Double, y: Double, button: Int, dx: Double, dy: Double): Boolean =
        mouseDragged(MouseButtonEvent(x, y, button), dx, dy)

    override fun keyPressed(key: Int, scanCode: Int, modifiers: Int): Boolean =
        keyPressed(KeyEvent(key, scanCode, modifiers))

    override fun keyReleased(key: Int, scanCode: Int, modifiers: Int): Boolean =
        keyReleased(KeyEvent(key, scanCode, modifiers))

    open fun keyReleased(event: KeyEvent): Boolean =
        super.keyReleased(event.key(), event.scancode(), event.modifiers())

    override fun charTyped(char: Char, modifiers: Int): Boolean =
        screenInput.charTyped(char, modifiers, ::charTyped)

    override fun mouseMoved(mouseX: Double, mouseY: Double) {
        if (ImGuiUtilApi.wantCaptureMouse()) return

        val event: MouseEvent = MouseEvent.createMoveEvent(mouseX, mouseY)
        root.dispatchEvent(event)
        super.mouseMoved(mouseX, mouseY)
    }

    open fun mouseClicked(e: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        if (ImGuiUtilApi.wantCaptureMouse()) return true

        val event: MouseEvent = MouseEvent.createPressEvent(e.x(), e.y(), e.button())
        root.dispatchEvent(event)

        return event.isConsumed || super.mouseClicked(e.x(), e.y(), e.button())
    }

    open fun mouseReleased(e: MouseButtonEvent): Boolean {
        if (ImGuiUtilApi.wantCaptureMouse()) return true

        val event: MouseEvent = MouseEvent.createReleaseEvent(e.x(), e.y(), e.button())
        root.dispatchEvent(event)
        return event.isConsumed || super.mouseReleased(e.x(), e.y(), e.button())
    }

    open fun mouseDragged(e: MouseButtonEvent, mouseX: Double, mouseY: Double): Boolean {
        if (ImGuiUtilApi.wantCaptureMouse()) return true

        val event: MouseEvent = MouseEvent.createDragEvent(e.x(), e.y(), e.button(), mouseX, mouseY)
        root.dispatchEvent(event)
        return event.isConsumed || super.mouseDragged(e.x(), e.y(), e.button(), mouseX, mouseY)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (ImGuiUtilApi.wantCaptureMouse()) return true

        val event = MouseEvent.createScrollEvent(mouseX, mouseY, scrollY)
        root.dispatchEvent(event)
        return event.isConsumed || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    open fun keyPressed(e: KeyEvent): Boolean {
        if (ImGuiUtilApi.wantCaptureKeyboard()) return true

        val event = GuiKeyEvent(
            EventType.KEY_PRESSED, e.key(), e.keycode(), e.modifiers()
        )
        root.dispatchEvent(event)
        return event.isConsumed || super.keyPressed(e.key(), e.scancode(), e.modifiers())
    }

    open fun charTyped(e: CharacterEvent): Boolean {
        if (ImGuiUtilApi.wantCaptureKeyboard()) return true

        val event = CharTypedEvent(e.codepoint())
        root.dispatchEvent(event)
        if (event.isConsumed) return true
        return dispatchVanillaCharacter(e)
    }

    private fun dispatchVanillaCharacter(e: CharacterEvent): Boolean {
        var consumed = false
        for (char in Character.toChars(e.codepoint())) {
            consumed = super.charTyped(char, e.modifiers()) || consumed
        }
        return consumed
    }
}
