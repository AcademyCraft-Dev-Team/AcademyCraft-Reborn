package org.academy.api.client.gui.screen

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component

abstract class UiScreen @JvmOverloads protected constructor(
    title: Component,
    font: Font = Minecraft.getInstance().font
) : Screen(Minecraft.getInstance(), font, title), ScreenUiHost {
    final override val screenUi = ScreenUi()

    override fun init() = screenUi.rebuild { onInit() }

    protected abstract fun onInit()

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        extractUiLayer(graphics)
    }

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        extractBlurredBackground(graphics)
        extractTransparentBackground(graphics)
        minecraft.gui.hud.extractDeferredSubtitles()
    }

    override fun removed() {
        try {
            super.removed()
        } finally {
            screenUi.detach()
        }
    }

    override fun mouseMoved(mouseX: Double, mouseY: Double) {
        if (!screenUi.mouseMoved(mouseX, mouseY)) super.mouseMoved(mouseX, mouseY)
    }

    override fun mouseClicked(e: MouseButtonEvent, isDoubleClick: Boolean): Boolean =
        screenUi.mouseClicked(e) || super.mouseClicked(e, isDoubleClick)

    override fun mouseReleased(e: MouseButtonEvent): Boolean =
        screenUi.mouseReleased(e) || super.mouseReleased(e)

    override fun mouseDragged(e: MouseButtonEvent, mouseX: Double, mouseY: Double): Boolean =
        screenUi.mouseDragged(e, mouseX, mouseY) || super.mouseDragged(e, mouseX, mouseY)

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean =
        screenUi.mouseScrolled(mouseX, mouseY, scrollY) || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)

    override fun keyPressed(e: KeyEvent): Boolean = screenUi.keyPressed(e) || super.keyPressed(e)

    override fun keyReleased(e: KeyEvent): Boolean = screenUi.keyReleased(e) || super.keyReleased(e)

    override fun charTyped(e: CharacterEvent): Boolean = screenUi.charTyped(e) || super.charTyped(e)
}
