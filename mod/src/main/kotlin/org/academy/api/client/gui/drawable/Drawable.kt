package org.academy.api.client.gui.drawable

import net.minecraft.util.FastColor.ARGB32
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.widget.Widget

interface Drawable {
    fun draw(context: Canvas, widget: Widget)
}

internal inline fun drawPaddedContent(
    context: Canvas,
    widget: Widget,
    tintColor: Int,
    body: (
        context: Canvas,
        width: Float,
        height: Float,
        r: Float,
        g: Float,
        b: Float,
        alpha: Float
    ) -> Unit
) {
    val lp = widget.layoutParams
    val contentWidth = widget.width - lp.paddingLeft - lp.paddingRight
    val contentHeight = widget.height - lp.paddingTop - lp.paddingBottom
    if (contentWidth <= 0 || contentHeight <= 0) return

    val alpha = ARGB32.alpha(tintColor) / 255.0f
    if (alpha <= 0 || context.accumulatedAlpha <= 0f) return

    context.pose().pushPose()
    context.pose().translate(lp.paddingLeft, lp.paddingTop)
    body(
        context,
        contentWidth,
        contentHeight,
        ARGB32.red(tintColor) / 255.0f,
        ARGB32.green(tintColor) / 255.0f,
        ARGB32.blue(tintColor) / 255.0f,
        alpha
    )
    context.pose().popPose()
}
