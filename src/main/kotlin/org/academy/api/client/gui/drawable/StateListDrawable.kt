package org.academy.api.client.gui.drawable

import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.widget.Widget

class StateListDrawable : Drawable {
    private data class StatePair(val mask: Int, val drawable: Drawable?)

    private val stateList: MutableList<StatePair> = ArrayList()
    private var defaultDrawable: Drawable? = null

    internal fun resolve(widget: Widget): Drawable? {
        val currentState = widget.getWidgetState()
        for ((mask, drawable) in stateList) {
            if ((currentState and mask) == mask) return drawable
        }
        return defaultDrawable
    }

    override fun draw(context: Canvas, widget: Widget) {
        resolve(widget)?.draw(context, widget)
    }

    fun addState(stateMask: Int, drawable: Drawable?) {
        stateList.add(StatePair(stateMask, drawable))
    }

    fun setDefault(drawable: Drawable?) {
        defaultDrawable = drawable
    }
}
