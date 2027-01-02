package org.academy.api.client.gui.screen

import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import org.academy.api.client.gui.event.MouseButtonEvent
import org.academy.api.client.input.CharacterEvent
import org.academy.api.client.input.KeyEvent

abstract class UiScreen protected constructor(title: Component) : Screen(title), ScreenUiHost {
    private val screenInput = ScreenInput()
    final override val screenUi = ScreenUi()

    override fun init() = screenUi.rebuild { onInit() }

    protected abstract fun onInit()

    override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, a: Float) {
        renderBackground(graphics, mouseX, mouseY, a)
        extractUiLayer(graphics)
    }

    override fun renderBackground(graphics: GuiGraphics, mouseX: Int, mouseY: Int, a: Float) {
        renderBlurredBackground(a)
        renderTransparentBackground(graphics)
    }

    override fun removed() {
        try {
            super.removed()
        } finally {
            screenUi.detach()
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

    override fun charTyped(char: Char, modifiers: Int): Boolean =
        screenInput.charTyped(char, modifiers, ::charTyped)

    override fun mouseMoved(mouseX: Double, mouseY: Double) {
        if (!screenUi.mouseMoved(mouseX, mouseY)) super.mouseMoved(mouseX, mouseY)
    }

    open fun mouseClicked(e: MouseButtonEvent, isDoubleClick: Boolean): Boolean =
        screenUi.mouseClicked(e) || super.mouseClicked(e.x(), e.y(), e.button())

    open fun mouseReleased(e: MouseButtonEvent): Boolean =
        screenUi.mouseReleased(e) || super.mouseReleased(e.x(), e.y(), e.button())

    open fun mouseDragged(e: MouseButtonEvent, mouseX: Double, mouseY: Double): Boolean =
        screenUi.mouseDragged(e, mouseX, mouseY) || super.mouseDragged(e.x(), e.y(), e.button(), mouseX, mouseY)

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean =
        screenUi.mouseScrolled(mouseX, mouseY, scrollY) || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)

    open fun keyPressed(e: KeyEvent): Boolean = screenUi.keyPressed(e) || super.keyPressed(e.key(), e.scancode(), e.modifiers())

    open fun keyReleased(e: KeyEvent): Boolean = screenUi.keyReleased(e) || super.keyReleased(e.key(), e.scancode(), e.modifiers())

    open fun charTyped(e: CharacterEvent): Boolean = screenUi.charTyped(e) || dispatchVanillaCharacter(e)

    private fun dispatchVanillaCharacter(e: CharacterEvent): Boolean {
        var consumed = false
        for (char in Character.toChars(e.codepoint())) {
            consumed = super.charTyped(char, e.modifiers()) || consumed
        }
        return consumed
    }
}
