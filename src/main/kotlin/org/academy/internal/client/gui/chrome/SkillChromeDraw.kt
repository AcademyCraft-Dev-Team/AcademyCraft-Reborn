package org.academy.internal.client.gui.chrome

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.util.ARGB
import org.academy.api.client.gui.command.FillRectDrawCommand
import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.widget.AbstractWidget
import org.academy.internal.client.ability.mentalout.ProgramUiGraphics
import kotlin.math.round

/**
 * Pixel-exact, zero-overlap drawing primitives shared across all ACR skill GUIs.
 *
 * Every border and frame primitive guarantees that each edge/corner pixel is rasterized
 * at most once — eliminating both the 1px missing-corner gap bug and the double-blended
 * semi-transparent corner bright-spot artifact.
 */
object SkillChromeDraw {

    @JvmStatic
    @JvmOverloads
    fun snapPx(value: Float, guiScale: Float = currentGuiScale()): Float {
        val scale = guiScale.coerceAtLeast(1f)
        return round(value * scale) / scale
    }

    private fun currentGuiScale(): Float = try {
        UiEnvironment.get().guiScale.coerceAtLeast(1f)
    } catch (_: Throwable) {
        1f
    }

    /**
     * Core zero-overlap integer closed border:
     * - Top & bottom own the four corner pixels `[x, x + w)`
     * - Left & right strictly retract to `[y + t, y + h - t)`
     */
    @JvmStatic
    @JvmOverloads
    fun strokeRectExact(
        fill: (x0: Int, y0: Int, x1: Int, y1: Int, color: Int) -> Unit,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        color: Int,
        thickness: Int = 1
    ) {
        if (width <= 0 || height <= 0 || thickness <= 0 || (color ushr 24) == 0) return
        val t = minOf(thickness, width, height)
        fill(x, y, x + width, y + t, color)
        if (height > t) {
            val bottomT = minOf(t, height - t)
            fill(x, y + height - bottomT, x + width, y + height, color)
        }
        val innerTop = y + t
        val innerBottom = y + height - t
        if (innerBottom > innerTop) {
            fill(x, innerTop, x + t, innerBottom, color)
            if (width > t) {
                val rightT = minOf(t, width - t)
                fill(x + width - rightT, innerTop, x + width, innerBottom, color)
            }
        }
    }

    @JvmStatic
    @JvmOverloads
    fun strokeRectExact(
        graphics: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        color: Int,
        thickness: Int = 1
    ) = strokeRectExact(graphics::fill, x, y, width, height, color, thickness)

    @JvmStatic
    @JvmOverloads
    fun strokeRectExact(
        graphics: ProgramUiGraphics,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        color: Int,
        thickness: Int = 1
    ) = strokeRectExact(graphics::fill, x, y, width, height, color, thickness)

    /**
     * Draws the unified ACR Terminal-Glass outer panel shell:
     * 1. Translucent dark glass fill strictly inside `[x+1, x+w-1) × [y+1, y+h-1)` (no bleed under border)
     * 2. Mid-edge border segments excluding the four corner arm spans (zero overlap with brackets)
     * 3. Four welded L-shaped corner brackets (`cornerColor`), each corner pixel drawn exactly once
     */
    @JvmStatic
    @JvmOverloads
    fun drawTerminalFrame(
        fill: (x0: Int, y0: Int, x1: Int, y1: Int, color: Int) -> Unit,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        bgColor: Int = SkillGuiTokens.SURFACE_PANEL,
        edgeColor: Int = SkillGuiTokens.BORDER_OUTER,
        topHighlightColor: Int = SkillGuiTokens.BORDER_TOP_ACCENT,
        cornerColor: Int = SkillGuiTokens.BORDER_CORNER,
        bracketLen: Int = SkillGuiTokens.CORNER_BRACKET_LEN
    ) {
        if (width <= 0 || height <= 0) return
        if (width < 4 || height < 4) {
            fill(x, y, x + width, y + height, bgColor)
            return
        }
        val x1 = x + width
        val y1 = y + height
        val arm = bracketLen.coerceIn(1, minOf(width, height) / 2)

        // 1. Interior glass background strictly inset by 1px so outer frame alpha never compounds
        fill(x + 1, y + 1, x1 - 1, y1 - 1, bgColor)

        // 2. Non-overlapping mid-edge segments between corner brackets
        if (x + arm < x1 - arm) {
            fill(x + arm, y, x1 - arm, y + 1, topHighlightColor)
            fill(x + arm, y1 - 1, x1 - arm, y1, edgeColor)
        }
        if (y + arm < y1 - arm) {
            fill(x, y + arm, x + 1, y1 - arm, edgeColor)
            fill(x1 - 1, y + arm, x1, y1 - arm, edgeColor)
        }

        // 3. Four welded L-brackets (horizontal arms own corners; vertical arms retract by 1px)
        // Top-left
        fill(x, y, x + arm, y + 1, cornerColor)
        if (arm > 1) fill(x, y + 1, x + 1, y + arm, cornerColor)
        // Top-right
        fill(x1 - arm, y, x1, y + 1, cornerColor)
        if (arm > 1) fill(x1 - 1, y + 1, x1, y + arm, cornerColor)
        // Bottom-left
        fill(x, y1 - 1, x + arm, y1, cornerColor)
        if (arm > 1) fill(x, y1 - arm, x + 1, y1 - 1, cornerColor)
        // Bottom-right
        fill(x1 - arm, y1 - 1, x1, y1, cornerColor)
        if (arm > 1) fill(x1 - 1, y1 - arm, x1, y1 - 1, cornerColor)
    }

    @JvmStatic
    @JvmOverloads
    fun drawTerminalFrame(
        graphics: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        bgColor: Int = SkillGuiTokens.SURFACE_PANEL,
        edgeColor: Int = SkillGuiTokens.BORDER_OUTER,
        topHighlightColor: Int = SkillGuiTokens.BORDER_TOP_ACCENT,
        cornerColor: Int = SkillGuiTokens.BORDER_CORNER,
        bracketLen: Int = SkillGuiTokens.CORNER_BRACKET_LEN
    ) = drawTerminalFrame(
        graphics::fill, x, y, width, height,
        bgColor, edgeColor, topHighlightColor, cornerColor, bracketLen
    )

    @JvmStatic
    @JvmOverloads
    fun drawTerminalFrame(
        graphics: ProgramUiGraphics,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        bgColor: Int = SkillGuiTokens.SURFACE_PANEL,
        edgeColor: Int = SkillGuiTokens.BORDER_OUTER,
        topHighlightColor: Int = SkillGuiTokens.BORDER_TOP_ACCENT,
        cornerColor: Int = SkillGuiTokens.BORDER_CORNER,
        bracketLen: Int = SkillGuiTokens.CORNER_BRACKET_LEN
    ) = drawTerminalFrame(
        graphics::fill, x, y, width, height,
        bgColor, edgeColor, topHighlightColor, cornerColor, bracketLen
    )

    /**
     * Draws a restrained 2px category accent tick aligned vertically with the title bar.
     */
    @JvmStatic
    fun drawTitleAccentTick(
        fill: (Int, Int, Int, Int, Int) -> Unit,
        x: Int,
        y: Int,
        height: Int,
        accentColor: Int = SkillGuiTokens.ACCENT_NEUTRAL
    ) {
        if (height <= 0) return
        fill(x, y, x + 2, y + height, accentColor)
    }

    @JvmStatic
    fun drawTitleAccentTick(
        graphics: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        height: Int,
        accentColor: Int = SkillGuiTokens.ACCENT_NEUTRAL
    ) = drawTitleAccentTick(graphics::fill, x, y, height, accentColor)

    @JvmStatic
    fun drawTitleAccentTick(
        graphics: ProgramUiGraphics,
        x: Int,
        y: Int,
        height: Int,
        accentColor: Int = SkillGuiTokens.ACCENT_NEUTRAL
    ) = drawTitleAccentTick(graphics::fill, x, y, height, accentColor)

    /**
     * Draws a monochrome plane-ladder button surface (consistent with ControlTerminalScreen & TerminalHud).
     * Ordinary controls use fill planes without nested wireframe boxes; primary CTAs add a crisp closed border;
     * selected tabs/buttons display a 2px left indicator bar.
     */
    @JvmStatic
    @JvmOverloads
    fun drawPlaneControl(
        fill: (Int, Int, Int, Int, Int) -> Unit,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        enabled: Boolean = true,
        selected: Boolean = false,
        hovered: Boolean = false,
        primary: Boolean = false,
        accentColor: Int = SkillGuiTokens.ACCENT_NEUTRAL
    ) {
        if (width <= 0 || height <= 0) return
        val bg = when {
            !enabled -> SkillGuiTokens.CONTROL_DISABLED
            selected -> SkillGuiTokens.CONTROL_SELECTED
            primary && hovered -> SkillGuiTokens.CONTROL_PRIMARY_HOVER
            hovered -> SkillGuiTokens.CONTROL_HOVER
            primary -> SkillGuiTokens.CONTROL_PRIMARY_REST
            else -> SkillGuiTokens.CONTROL_REST
        }
        if (primary) {
            val edge = when {
                !enabled -> SkillGuiTokens.DIVIDER_INNER
                hovered -> SkillGuiTokens.TEXT_PRIMARY
                else -> SkillGuiTokens.BORDER_PRIMARY
            }
            if (width > 2 && height > 2) {
                fill(x + 1, y + 1, x + width - 1, y + height - 1, bg)
            }
            strokeRectExact(fill, x, y, width, height, edge)
        } else {
            fill(x, y, x + width, y + height, bg)
            if (selected && enabled && width >= 2) {
                fill(x, y, x + 2, y + height, accentColor)
            }
        }
    }

    @JvmStatic
    @JvmOverloads
    fun drawPlaneControl(
        graphics: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        enabled: Boolean = true,
        selected: Boolean = false,
        hovered: Boolean = false,
        primary: Boolean = false,
        accentColor: Int = SkillGuiTokens.ACCENT_NEUTRAL
    ) = drawPlaneControl(graphics::fill, x, y, width, height, enabled, selected, hovered, primary, accentColor)

    @JvmStatic
    @JvmOverloads
    fun drawPlaneControl(
        graphics: ProgramUiGraphics,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        enabled: Boolean = true,
        selected: Boolean = false,
        hovered: Boolean = false,
        primary: Boolean = false,
        accentColor: Int = SkillGuiTokens.ACCENT_NEUTRAL
    ) = drawPlaneControl(graphics::fill, x, y, width, height, enabled, selected, hovered, primary, accentColor)

    /**
     * Draws an underline-style input field (matching Data Terminal & Control Terminal input visual grammar).
     */
    @JvmStatic
    @JvmOverloads
    fun drawUnderlineInput(
        fill: (Int, Int, Int, Int, Int) -> Unit,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        focused: Boolean,
        invalid: Boolean = false,
        accentColor: Int = SkillGuiTokens.INPUT_RULE_FOCUS
    ) {
        if (width <= 0 || height <= 0) return
        val bg = if (focused) 0x30FFFFFF else SkillGuiTokens.SURFACE_INPUT
        val ruleColor = when {
            invalid -> SkillGuiTokens.SEMANTIC_DANGER
            focused -> accentColor
            else -> SkillGuiTokens.INPUT_RULE
        }
        if (height > 1) {
            fill(x, y, x + width, y + height - 1, bg)
        }
        fill(x, y + height - 1, x + width, y + height, ruleColor)
        if ((focused || invalid) && width >= 2 && height > 1) {
            fill(x, y, x + 2, y + height - 1, ruleColor)
        }
    }

    @JvmStatic
    @JvmOverloads
    fun drawUnderlineInput(
        graphics: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        focused: Boolean,
        invalid: Boolean = false,
        accentColor: Int = SkillGuiTokens.INPUT_RULE_FOCUS
    ) = drawUnderlineInput(graphics::fill, x, y, width, height, focused, invalid, accentColor)

    @JvmStatic
    @JvmOverloads
    fun drawUnderlineInput(
        graphics: ProgramUiGraphics,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        focused: Boolean,
        invalid: Boolean = false,
        accentColor: Int = SkillGuiTokens.INPUT_RULE_FOCUS
    ) = drawUnderlineInput(graphics::fill, x, y, width, height, focused, invalid, accentColor)

    /**
     * Draws a monochrome toggle switch identical to Academy's [org.academy.api.client.gui.widget.ToggleButtonWidget].
     */
    @JvmStatic
    @JvmOverloads
    fun drawToggleSwitch(
        fill: (Int, Int, Int, Int, Int) -> Unit,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        checked: Boolean,
        hovered: Boolean = false,
        enabled: Boolean = true
    ) {
        if (width < 6 || height < 4) return
        val track = when {
            !enabled -> SkillGuiTokens.CONTROL_DISABLED
            checked -> SkillGuiTokens.TOGGLE_TRACK_ON
            hovered -> SkillGuiTokens.CONTROL_HOVER
            else -> SkillGuiTokens.TOGGLE_TRACK_OFF
        }
        val thumb = when {
            !enabled -> SkillGuiTokens.TEXT_DISABLED
            checked -> SkillGuiTokens.TOGGLE_THUMB_ON
            else -> SkillGuiTokens.TOGGLE_THUMB_OFF
        }
        fill(x, y, x + width, y + height, track)
        val pad = 1
        val thumbSize = minOf(width - pad * 2, height - pad * 2).coerceAtLeast(2)
        val thumbX = if (checked) x + width - pad - thumbSize else x + pad
        val thumbY = y + (height - thumbSize) / 2
        fill(thumbX, thumbY, thumbX + thumbSize, thumbY + thumbSize, thumb)
    }

    @JvmStatic
    @JvmOverloads
    fun drawToggleSwitch(
        graphics: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        checked: Boolean,
        hovered: Boolean = false,
        enabled: Boolean = true
    ) = drawToggleSwitch(graphics::fill, x, y, width, height, checked, hovered, enabled)

    @JvmStatic
    @JvmOverloads
    fun drawToggleSwitch(
        graphics: ProgramUiGraphics,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        checked: Boolean,
        hovered: Boolean = false,
        enabled: Boolean = true
    ) = drawToggleSwitch(graphics::fill, x, y, width, height, checked, hovered, enabled)

    /**
     * Draws a slim vertical scrollbar consistent with `ControlTerminalScreen` and `ScrollBarWidget`.
     */
    @JvmStatic
    fun drawScrollBar(
        fill: (Int, Int, Int, Int, Int) -> Unit,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        scroll: Int,
        maxScroll: Int,
        visibleFraction: Float = 0.25f
    ) {
        if (width <= 0 || height <= 0 || maxScroll <= 0) return
        val minThumb = minOf(8, height)
        val thumbH = (height * visibleFraction.coerceIn(0.12f, 1f)).toInt().coerceIn(minThumb, height)
        val travel = (height - thumbH).coerceAtLeast(0)
        val thumbY = y + if (travel == 0) 0 else (travel * scroll.coerceIn(0, maxScroll)) / maxScroll
        fill(x, y, x + width, y + height, SkillGuiTokens.SCROLL_TRACK)
        fill(x, thumbY, x + width, thumbY + thumbH, SkillGuiTokens.SCROLL_THUMB)
    }

    @JvmStatic
    @JvmOverloads
    fun drawScrollBar(
        graphics: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        scroll: Int,
        maxScroll: Int,
        visibleFraction: Float = 0.25f
    ) = drawScrollBar(graphics::fill, x, y, width, height, scroll, maxScroll, visibleFraction)

    /**
     * Submits a filled rectangle directly to an Academy [Canvas].
     */
    @JvmStatic
    fun submitCanvasFill(context: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, color: Int) {
        val w = x1 - x0
        val h = y1 - y0
        if (w <= 0f || h <= 0f || (color ushr 24) == 0) return
        context.pose().pushPose()
        context.pose().translate(x0, y0)
        context.submit(
            FillRectDrawCommand(
                w,
                h,
                ARGB.red(color) / 255f,
                ARGB.green(color) / 255f,
                ARGB.blue(color) / 255f,
                (ARGB.alpha(color) / 255f) * context.accumulatedAlpha
            )
        )
        context.pose().popPose()
    }
}

/**
 * Academy UI Widget that draws the zero-overlap Terminal-Glass panel frame (`drawTerminalFrame`)
 * directly in the `UiContext` / `Canvas` pipeline for Widget-tree-based screens.
 */
class TerminalFrameWidget @JvmOverloads constructor(
    var bgColor: Int = SkillGuiTokens.SURFACE_PANEL,
    var edgeColor: Int = SkillGuiTokens.BORDER_OUTER,
    var topHighlightColor: Int = SkillGuiTokens.BORDER_TOP_ACCENT,
    var cornerColor: Int = SkillGuiTokens.BORDER_CORNER,
    var bracketLen: Int = SkillGuiTokens.CORNER_BRACKET_LEN
) : AbstractWidget() {

    override fun render(context: Canvas) {
        if (!isVisible()) return
        val w = width.toInt()
        val h = height.toInt()
        if (w <= 0 || h <= 0) return
        SkillChromeDraw.drawTerminalFrame(
            fill = { x0, y0, x1, y1, color ->
                SkillChromeDraw.submitCanvasFill(context, x0.toFloat(), y0.toFloat(), x1.toFloat(), y1.toFloat(), color)
            },
            x = 0,
            y = 0,
            width = w,
            height = h,
            bgColor = bgColor,
            edgeColor = edgeColor,
            topHighlightColor = topHighlightColor,
            cornerColor = cornerColor,
            bracketLen = bracketLen
        )
    }
}
