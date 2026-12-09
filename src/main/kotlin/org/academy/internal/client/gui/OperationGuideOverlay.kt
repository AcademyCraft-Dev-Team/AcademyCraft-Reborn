package org.academy.internal.client.gui

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import net.minecraft.util.Util
import org.academy.internal.client.gui.chrome.SkillChromeDraw
import org.academy.internal.client.gui.chrome.SkillGuiTokens

class OperationGuideOverlay {
    private var referenceOpen = false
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
        val right = hoveredRight(graphics, font, mouseX, mouseY, panelRight, panelTop) ?: return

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
        SkillChromeDraw.drawTerminalFrame(graphics, x, below, width, height, bgColor = SkillGuiTokens.SURFACE_POPUP)
        for (index in 0 until textRows) {
            val y = below + PADDING + index * lineHeight
            if (index == textRows - 1 && textRows < lines.size) {
                graphics.text(font, Component.literal("…"), x + PADDING, y, WHITE, false)
            } else {
                graphics.text(font, lines[index], x + PADDING, y, WHITE, false)
            }
        }
    }

    fun renderReference(
        graphics: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        panelRight: Int,
        labelY: Int,
        leftSection: Component,
        rightSection: Component
    ) {
        val right = minOf(panelRight, graphics.guiWidth()) - MARGIN
        val left = right - referenceWidth(font) + MARGIN
        val hovered = mouseX in left until right && mouseY in labelY - 2 until labelY + 12
        graphics.text(font, QUESTION, left + PADDING, labelY, if (hovered || referenceOpen) WHITE else DIM, false)
        if (!hovered) reset()
        val now = Util.getMillis()
        val first = if (hovered) enteredAt ?: now.also { enteredAt = it } else now
        if (!referenceOpen && now - first < HOVER_DELAY_MS) return
        val width = minOf(464, graphics.guiWidth() - MARGIN * 2)
        val columnWidth = (width - PADDING * 3) / 2
        val top = labelY + 14
        val availableHeight = graphics.guiHeight() - top - MARGIN - PADDING * 2
        if (columnWidth < 1 || availableHeight < 1) return

        val columns = listOf(leftSection, rightSection).map { font.split(it, columnWidth) }
        val lineHeight = font.lineHeight + 1
        val rows = columns.maxOf { it.size }
        if (rows == 0) return
        val lineStride = minOf(lineHeight, availableHeight / rows).coerceAtLeast(font.lineHeight)
        val scale = minOf(1f, availableHeight.toFloat() / (rows * lineStride))
        val height = kotlin.math.ceil(rows * lineStride * scale).toInt() + PADDING * 2
        val x = (right - width).coerceIn(MARGIN, graphics.guiWidth() - MARGIN - width)
        graphics.nextStratum()
        SkillChromeDraw.drawTerminalFrame(graphics, x, top, width, height, bgColor = SkillGuiTokens.SURFACE_POPUP)
        val divider = x + PADDING + columnWidth + PADDING / 2
        graphics.fill(divider, top + PADDING, divider + 1, top + height - PADDING, 0x40FFFFFF)
        val pose = graphics.pose()
        for ((index, lines) in columns.withIndex()) {
            pose.pushMatrix()
            pose.translate((x + PADDING + index * (columnWidth + PADDING)).toFloat(), (top + PADDING).toFloat())
            pose.scale(scale, scale)
            for ((row, line) in lines.withIndex()) {
                graphics.text(font, line, 0, row * lineStride, if (row == 0) WHITE else DIM, false)
            }
            pose.popMatrix()
        }
    }

    fun toggleReference(font: Font, mouseX: Double, mouseY: Double, panelRight: Int, labelY: Int): Boolean {
        if (mouseX < panelRight - referenceWidth(font) || mouseX >= panelRight - MARGIN ||
            mouseY < labelY - 2 || mouseY >= labelY + 12
        ) return false
        referenceOpen = !referenceOpen
        reset()
        return true
    }

    fun closeReference(): Boolean {
        val wasOpen = referenceOpen
        referenceOpen = false
        reset()
        return wasOpen
    }

    private fun hoveredRight(
        graphics: GuiGraphicsExtractor, font: Font, mouseX: Int, mouseY: Int, panelRight: Int, labelY: Int
    ): Int? {
        val label = label(graphics.guiWidth())
        val right = minOf(panelRight, graphics.guiWidth()) - MARGIN
        val left = right - font.width(label) - PADDING * 2
        val hovered = mouseX in left until right && mouseY in labelY - 2 until labelY + 12
        graphics.text(font, label, left + PADDING, labelY, if (hovered) WHITE else DIM, false)
        if (!hovered) {
            reset()
            return null
        }
        val now = Util.getMillis()
        val first = enteredAt ?: now.also { enteredAt = it }
        return right.takeIf { now - first >= HOVER_DELAY_MS }
    }

    companion object {
        fun referenceWidth(font: Font): Int = font.width(QUESTION) + MARGIN + PADDING * 2

        private fun label(screenWidth: Int): Component = if (screenWidth >= 350)
            Component.translatable("screen.academy.operation_guide") else Component.literal("?")

        private const val HOVER_DELAY_MS = 300L
        private val QUESTION = Component.literal("?")
        private const val MAX_WIDTH = 260
        private const val PADDING = 6
        private const val MARGIN = 4
        private const val WHITE = -1
        private const val DIM = 0xBFFFFFFF.toInt()
        private const val BODY = 0xF0161B1D.toInt()
    }
}
