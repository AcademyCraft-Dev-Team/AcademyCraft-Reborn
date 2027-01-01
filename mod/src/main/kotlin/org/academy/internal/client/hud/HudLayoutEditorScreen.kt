package org.academy.internal.client.hud

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.academy.api.client.gui.chrome.SkillChromeDraw
import org.academy.api.client.hud.HudLayout
import org.academy.api.client.hud.HudLayoutConfig
import org.academy.api.client.util.ClientUtil
import org.academy.internal.client.gui.AcademyGuiFont
import kotlin.math.roundToInt

class HudLayoutEditorScreen(private val previousScreen: Screen?) : Screen(
    Minecraft.getInstance(), AcademyGuiFont.get(), Component.translatable("hud.academy.layout.title")
) {
    private val regions = HudLayout.availableRegions()
    private var grabbed: HudLayout.Region? = null
    private var grabStartX = 0.0
    private var grabStartY = 0.0
    private var initialTranslateX = 0f
    private var initialTranslateY = 0f
    private val buttonY get() = height - BUTTON_HEIGHT - 8
    private val resetX get() = width / 2 - BUTTON_WIDTH - BUTTON_GAP / 2
    private val doneX get() = width / 2 + BUTTON_GAP / 2

    override fun isPauseScreen(): Boolean = false

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        graphics.fill(0, 0, width, height, DIM)
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        val hiddenLabel = Component.translatable("hud.academy.layout.hidden").string
        for (region in regions) {
            val rect = region.rect()
            val x0 = rect.x.roundToInt()
            val y0 = rect.y.roundToInt()
            val x1 = (rect.x + rect.width).roundToInt()
            val y1 = (rect.y + rect.height).roundToInt()
            val fill = when {
                region.hidden -> HIDDEN_FILL
                region == grabbed -> FILL_ACTIVE
                else -> FILL
            }
            graphics.fill(x0, y0, x1, y1, fill)
            SkillChromeDraw.strokeRectExact(
                graphics, x0, y0, maxOf(1, x1 - x0), maxOf(1, y1 - y0), if (region.hidden) HIDDEN_BOX else TEXT
            )
            val labelX = maxOf(0, x0) + 2
            val labelY = maxOf(0, y0) + 2
            val available = minOf(width, x1) - labelX - 2
            if (available <= 0 || labelY + font.lineHeight > minOf(height, y1)) continue
            val label = Component.translatable(region.nameKey).string + "  " + (region.scaleXY * 100f).roundToInt() +
                    "%" + if (region.hidden) "  $hiddenLabel" else ""
            val shown = fit(label, available)
            graphics.text(font, shown, labelX, labelY, if (region.hidden) TEXT_DIM else TEXT, false)
            if (shown != label && mouseX in labelX..labelX + available && mouseY in labelY..labelY + font.lineHeight) {
                graphics.setTooltipForNextFrame(font, Component.literal(label), mouseX, mouseY)
            }
        }

        drawInstructions(graphics)
        drawButton(graphics, resetX, Component.translatable("hud.academy.layout.reset"), mouseX, mouseY)
        drawButton(graphics, doneX, Component.translatable("hud.academy.layout.done"), mouseX, mouseY)
    }

    private fun drawInstructions(graphics: GuiGraphicsExtractor) {
        val hint = Component.translatable("hud.academy.layout.hint")
        val textWidth = minOf(width - 24, maxOf(font.width(title), font.width(hint)))
        if (textWidth <= 0) return
        val lines = font.split(hint, textWidth)
        val stride = font.lineHeight + 2
        val top = buttonY - (lines.size + 1) * stride - 5
        val left = (width - textWidth) / 2 - 5
        graphics.fill(left, top - 3, left + textWidth + 10, buttonY - 3, 0xD0141414.toInt())
        val titleText = fit(title.string, textWidth)
        graphics.text(font, titleText, (width - font.width(titleText)) / 2, top, TEXT, false)
        for ((i, line) in lines.withIndex()) {
            graphics.text(font, line, (width - font.width(line)) / 2, top + (i + 1) * stride, TEXT_DIM, false)
        }
    }

    private fun fit(label: String, available: Int): String {
        if (font.width(label) <= available) return label
        val remaining = available - font.width("\u2026")
        return if (remaining <= 0) "" else font.plainSubstrByWidth(label, remaining) + "\u2026"
    }

    private fun overButton(x: Int, mouseX: Double, mouseY: Double): Boolean =
        mouseX >= x && mouseX <= x + BUTTON_WIDTH && mouseY >= buttonY && mouseY <= buttonY + BUTTON_HEIGHT

    private fun drawButton(graphics: GuiGraphicsExtractor, x: Int, label: Component, mouseX: Int, mouseY: Int) {
        val hovered = overButton(x, mouseX.toDouble(), mouseY.toDouble())
        graphics.fill(x, buttonY, x + BUTTON_WIDTH, buttonY + BUTTON_HEIGHT, if (hovered) 0x40FFFFFF else 0x20FFFFFF)
        SkillChromeDraw.strokeRectExact(graphics, x, buttonY, BUTTON_WIDTH, BUTTON_HEIGHT, TEXT)
        val shown = fit(label.string, BUTTON_WIDTH - 8)
        graphics.text(font, shown, x + (BUTTON_WIDTH - font.width(shown)) / 2, buttonY + 6, TEXT, false)
    }

    private fun regionAt(x: Double, y: Double) = regions.lastOrNull { it.rect().contains(x, y) }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        val x = event.x()
        val y = event.y()
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            if (overButton(resetX, x, y)) {
                ClientUtil.playDownSound()
                HudLayout.resetAll()
                saveAndRebuild()
                return true
            }
            if (overButton(doneX, x, y)) {
                ClientUtil.playDownSound()
                onClose()
                return true
            }
        }
        val region = regionAt(x, y) ?: return true
        when (event.button()) {
            InputConstants.MOUSE_BUTTON_RIGHT -> {
                ClientUtil.playDownSound()
                region.toggleHidden()
                saveAndRebuild()
            }

            InputConstants.MOUSE_BUTTON_LEFT -> {
                grabbed = region
                grabStartX = x
                grabStartY = y
                initialTranslateX = region.translateX
                initialTranslateY = region.translateY
            }
        }
        return true
    }

    override fun mouseDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean {
        val region = grabbed
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT || region == null) {
            return super.mouseDragged(event, dragX, dragY)
        }
        region.setTranslate(
            initialTranslateX + (event.x() - grabStartX).toFloat(),
            initialTranslateY + (event.y() - grabStartY).toFloat()
        )
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT || grabbed == null) return super.mouseReleased(event)
        grabbed = null
        saveAndRebuild()
        return true
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        val region = regionAt(mouseX, mouseY)
        if (region == null || scrollY == 0.0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        region.scaleXY += if (scrollY > 0.0) SCALE_STEP else -SCALE_STEP
        saveAndRebuild()
        return true
    }

    override fun onClose() {
        saveAndRebuild()
        minecraft.gui.setScreen(previousScreen)
    }

    private fun saveAndRebuild() {
        HudLayoutConfig.save()
        HudManager.rebuildHudLayouts()
    }

    private companion object {
        const val SCALE_STEP = 0.05f
        const val BUTTON_WIDTH = 100
        const val BUTTON_HEIGHT = 20
        const val BUTTON_GAP = 6
        const val DIM = 0x66000000
        const val FILL = 0x18FFFFFF
        const val FILL_ACTIVE = 0x30FFFFFF
        const val HIDDEN_FILL = 0x0CFFFFFF
        const val HIDDEN_BOX = 0x66FFFFFF
        const val TEXT = 0xFFFFFFFF.toInt()
        const val TEXT_DIM = 0x99FFFFFF.toInt()
    }
}
