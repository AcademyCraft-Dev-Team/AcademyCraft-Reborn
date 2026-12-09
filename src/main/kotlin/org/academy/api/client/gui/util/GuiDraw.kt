package org.academy.api.client.gui.util

import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * Draws a closed, non-overlapping 1px rectangular border.
 * Top and bottom edges own the four corner pixels; left and right edges are strictly inset
 * vertically so translucent borders never double-blend at corners or leave 1px corner gaps.
 */
@JvmOverloads
fun border(graphics: GuiGraphicsExtractor, x: Int, y: Int, width: Int, height: Int, color: Int, thickness: Int = 1) {
    if (width <= 0 || height <= 0 || thickness <= 0 || (color ushr 24) == 0) return
    val t = minOf(thickness, width, height)
    graphics.fill(x, y, x + width, y + t, color)
    if (height > t) {
        val bottomThickness = minOf(t, height - t)
        graphics.fill(x, y + height - bottomThickness, x + width, y + height, color)
    }
    val innerTop = y + t
    val innerBottom = y + height - t
    if (innerBottom > innerTop) {
        graphics.fill(x, innerTop, x + t, innerBottom, color)
        if (width > t) {
            val rightThickness = minOf(t, width - t)
            graphics.fill(x + width - rightThickness, innerTop, x + width, innerBottom, color)
        }
    }
}
