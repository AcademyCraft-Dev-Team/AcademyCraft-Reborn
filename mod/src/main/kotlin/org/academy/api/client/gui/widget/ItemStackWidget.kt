package org.academy.api.client.gui.widget

import net.minecraft.world.item.ItemStack
import org.academy.api.client.gui.command.ItemStackDrawCommand
import org.academy.api.client.gui.environment.UiItemRenderer
import org.academy.api.client.gui.layout.MeasureSpec
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.render.RenderMode

open class ItemStackWidget(stack: ItemStack) : AbstractWidget(), UiItemRenderer.Source {
    final override var stack: ItemStack = stack.copy()
        set(value) {
            field = value.copy()
            requestLayout()
            invalidate()
        }

    override fun onMeasure(widthMeasureSpec: MeasureSpec, heightMeasureSpec: MeasureSpec) {
        val lp = layoutParams
        setMeasuredDimension(
            resolveSize(ITEM_SIZE + lp.paddingLeft + lp.paddingRight, widthMeasureSpec),
            resolveSize(ITEM_SIZE + lp.paddingTop + lp.paddingBottom, heightMeasureSpec)
        )
    }

    override fun renderInternal(context: Canvas) {
        background?.draw(context, this)
        drawItem(context)
        foreground?.draw(context, this)
    }

    private fun drawItem(context: Canvas) {
        if (stack.isEmpty) return
        if (context.mode == RenderMode.NORMAL && context.currentScissor()
                ?.let { context.viewport.pixels(it).isEmpty } == true
        ) {
            return
        }

        val lp = layoutParams
        val paddedWidth = width - lp.paddingLeft - lp.paddingRight
        val paddedHeight = height - lp.paddingTop - lp.paddingBottom
        if (paddedWidth <= 0f || paddedHeight <= 0f) return

        val item = ItemStackDrawCommand.extract(this, paddedWidth, paddedHeight, context.accumulatedAlpha) ?: return
        context.pose().pushPose()
        try {
            context.pose().translate(lp.paddingLeft, lp.paddingTop)
            context.submit(item)
        } finally {
            context.pose().popPose()
        }
    }

    companion object {
        const val ITEM_SIZE = 16f
    }
}
