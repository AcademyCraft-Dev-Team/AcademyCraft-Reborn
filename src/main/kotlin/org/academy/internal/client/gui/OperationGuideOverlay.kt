package org.academy.internal.client.gui

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import net.minecraft.util.Util

class OperationGuideOverlay {
    private var enteredAt: Long? = null

    fun reset() {
        enteredAt = null
    }

    fun render(
        graphics: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        panelRight: Int,
        panelTop: Int,
        guide: Component
    ) {
        val fullLabel = Component.translatable("screen.academy.operation_guide")
        val compactLabel = Component.literal("?")
        val label = if (graphics.guiWidth() >= 350) fullLabel else compactLabel
        val right = minOf(panelRight, graphics.guiWidth()) - MARGIN
        val left = right - font.width(label) - PADDING * 2
        val hovered = mouseX in left until right && mouseY in panelTop - 2 until panelTop + 12
        graphics.text(font, label, left + PADDING, panelTop, if (hovered) WHITE else DIM, false)
        if (!hovered) {
            reset()
            return
        }
        val now = Util.getMillis()
        val first = enteredAt ?: now.also { enteredAt = it }
        if (now - first < HOVER_DELAY_MS) return

        val width = minOf(MAX_WIDTH, graphics.guiWidth() - MARGIN * 2)
        if (width <= PADDING * 2) return
        val lines = font.split(guide, width - PADDING * 2)
        val lineHeight = font.lineHeight + 2
        val below = panelTop + 14
        val capacity = (graphics.guiHeight() - below - MARGIN - PADDING * 2) / lineHeight
        if (lines.isEmpty() || capacity < 1) return
        val textRows = minOf(lines.size, capacity)
        val height = textRows * lineHeight + PADDING * 2
        val x = (right - width).coerceIn(MARGIN, graphics.guiWidth() - MARGIN - width)
        graphics.nextStratum()
        graphics.fill(x, below, x + width, below + height, BODY)
        graphics.fill(x, below, x + width, below + 1, DIM)
        for (index in 0 until textRows) {
            val y = below + PADDING + index * lineHeight
            if (index == textRows - 1 && textRows < lines.size) {
                graphics.text(font, Component.literal("…"), x + PADDING, y, WHITE, false)
            } else {
                graphics.text(font, lines[index], x + PADDING, y, WHITE, false)
            }
        }
    }

    private companion object {
        const val HOVER_DELAY_MS = 300L
        const val MAX_WIDTH = 260
        const val PADDING = 6
        const val MARGIN = 4
        const val WHITE = -1
        const val DIM = 0xBFFFFFFF.toInt()
        const val BODY = 0xF0161B1D.toInt()
    }
}
