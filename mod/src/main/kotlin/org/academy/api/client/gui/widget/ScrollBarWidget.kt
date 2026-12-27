package org.academy.api.client.gui.widget

import net.minecraft.util.FastColor.ARGB32
import net.minecraft.util.Mth
import org.academy.api.client.gui.command.FillRectDrawCommand
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.render.Canvas

open class ScrollBarWidget(orientation: Orientation) :
    DragBarWidget(orientation) {
    var panel: ScrollPanelWidget? = null
        set(value) {
            if (field !== value) {
                field = value
                if (value != null) {
                    value.addScrollChangeListener { invalidate() }
                }
            }
        }

    constructor(panel: ScrollPanelWidget, orientation: Orientation) : this(orientation) {
        this.panel = panel
    }

    override fun render(context: Canvas) {
        if (!isVisible()) return

        // Accumulated alpha already includes every ancestor; multiply only the
        // widget's own alpha (getAbsoluteAlpha() would double-count ancestors).
        val finalAlpha = alpha * context.accumulatedAlpha

        context.pose().pushPose()
        run {
            if (isShowBackground) renderTrack(context, finalAlpha)
            renderThumb(context, finalAlpha)
        }
        context.pose().popPose()
    }

    private fun renderTrack(context: Canvas, finalAlpha: Float) {
        val trackAlpha = ARGB32.alpha(trackColor) / 255.0f * finalAlpha
        val r = ARGB32.red(trackColor) / 255.0f
        val g = ARGB32.green(trackColor) / 255.0f
        val b = ARGB32.blue(trackColor) / 255.0f
        val trackCommand = FillRectDrawCommand(width, height, r, g, b, trackAlpha)
        context.submit(trackCommand)
    }

    private fun renderThumb(context: Canvas, finalAlpha: Float) {
        val thumbStart = thumbPosition
        val thumbSize = thumbSize

        val thumbAlpha = ARGB32.alpha(thumbColor) / 255.0f * finalAlpha
        val r = ARGB32.red(thumbColor) / 255.0f
        val g = ARGB32.green(thumbColor) / 255.0f
        val b = ARGB32.blue(thumbColor) / 255.0f

        context.pose().pushPose()
        context.pose().translate(0.0f, 0.0f)

        if (orientation == Orientation.HORIZONTAL) {
            context.pose().translate(thumbStart, 0.0f)
            val thumbCommand = FillRectDrawCommand(thumbSize, height, r, g, b, thumbAlpha)
            context.submit(thumbCommand)
        } else {
            context.pose().translate(0.0f, thumbStart)
            val thumbCommand = FillRectDrawCommand(width, thumbSize, r, g, b, thumbAlpha)
            context.submit(thumbCommand)
        }

        context.pose().popPose()
    }

    override val thumbSize: Float
        get() {
            val p = panel ?: return 0f
            val maxScroll = p.maxScroll

            val viewSize = if (orientation == Orientation.HORIZONTAL) p.width else p.height
            val contentSize = maxScroll + viewSize
            val ratio = viewSize / contentSize
            return Mth.clamp(ratio * trackSize, 16.0f, trackSize)
        }

    override val thumbPosition: Float
        get() {
            val p = panel ?: return 0f
            val maxScroll = p.maxScroll
            if (maxScroll <= 0.0f) return 0.0f

            val track = trackSize - thumbSize
            val ratio = p.scrollY / maxScroll
            return Mth.clamp(ratio * track, 0f, track)
        }

    override fun updateTargetFromMouse(mouse: Float) {
        val p = panel ?: return
        val maxScroll = p.maxScroll
        if (maxScroll <= 0.0f) return

        val track = trackSize - thumbSize
        if (track <= 0.0f) return

        val ratio = Mth.clamp((mouse - dragOffset) / track, 0.0f, 1.0f)
        p.setScrollTarget(ratio * maxScroll)
    }
}
