package org.academy.internal.client.gui.chrome

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import org.academy.api.client.gui.text.shape.TextMeasurer
import kotlin.math.roundToInt

/**
 * Shared typography and optical alignment helpers for all ACR skill GUIs.
 * Prevents tiny unreadable text at compact scales, eliminates `pose.scale` text squishing,
 * and ensures consistent vertical optical centering across English and CJK glyphs.
 */
object SkillTypography {

    /**
     * Optical vertical center for Minecraft [Font] (including [org.academy.internal.client.gui.AcademyGuiFont]).
     */
    @JvmStatic
    fun centerY(boxY: Int, boxHeight: Int, font: Font): Int =
        boxY + (boxHeight - font.lineHeight + 1) / 2

    /**
     * Optical vertical center for Academy [TextMeasurer] / [org.academy.api.client.gui.text.record.TextPainter].
     */
    @JvmStatic
    fun opticalCenterY(boxY: Float, boxHeight: Float, fontSize: Float): Float {
        val visualH = TextMeasurer.measureHeight("Ag中", fontSize)
        return SkillChromeDraw.snapPx(boxY + (boxHeight - visualH) * 0.5f)
    }

    /**
     * Clamps any dynamically scaled font size so captions never collapse into unreadable sub-6.5px text.
     */
    @JvmStatic
    fun clampedFontSize(preferred: Float, uiScale: Float, minSize: Float = SkillGuiTokens.FONT_MIN_READABLE): Float =
        (preferred * uiScale).coerceAtLeast(minSize)

    /**
     * Single-line ellipsis clipping using [Font].
     */
    @JvmStatic
    fun ellipsize(font: Font, text: String, maxWidth: Int): String {
        if (maxWidth <= 0 || text.isEmpty()) return ""
        if (font.width(text) <= maxWidth) return text
        val ellipsis = "…"
        val available = maxWidth - font.width(ellipsis)
        if (available < 0) return ""
        return font.plainSubstrByWidth(text, available) + ellipsis
    }

    /**
     * Draws an optically centered single-line label and optionally registers a full tooltip when clipped.
     */
    @JvmStatic
    @JvmOverloads
    fun drawLabel(
        graphics: GuiGraphicsExtractor,
        font: Font,
        value: Component,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        color: Int,
        mouseX: Int = Int.MIN_VALUE,
        mouseY: Int = Int.MIN_VALUE,
        centered: Boolean = false,
        alignRight: Boolean = false,
        tooltipOnClip: Boolean = true
    ) {
        if (width <= 0 || height <= 0) return
        val raw = value.string
        val shown = ellipsize(font, raw, width)
        if (shown.isNotEmpty()) {
            val drawX = when {
                centered -> x + ((width - font.width(shown)) / 2f).roundToInt()
                alignRight -> x + width - font.width(shown)
                else -> x
            }
            val drawY = centerY(y, height, font)
            if (height < font.lineHeight) {
                graphics.enableScissor(x, y, x + width, y + height)
                graphics.text(font, shown, drawX, drawY, color, false)
                graphics.disableScissor()
            } else {
                graphics.text(font, shown, drawX, drawY, color, false)
            }
        }
        if (tooltipOnClip && raw.isNotEmpty() && shown != raw &&
            mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height
        ) {
            graphics.setTooltipForNextFrame(font, value, mouseX, mouseY)
        }
    }
}
