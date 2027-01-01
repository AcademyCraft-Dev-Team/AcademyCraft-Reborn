package org.academy.api.client.gui.widget

import com.mojang.blaze3d.platform.InputConstants

import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.layout.Orientation

abstract class DragBarWidget(protected val orientation: Orientation) : AbstractWidget() {
    var isShowBackground: Boolean = true
        protected set
    protected var dragOffset: Float = 0f
    var thumbColor: Int = -0x555556
        protected set
    var trackColor: Int = -0xdfdfe0
        protected set
    private var isDragging = false

    init {
        isClickable = true
    }

    protected abstract val thumbSize: Float

    protected abstract val thumbPosition: Float

    protected abstract fun updateTargetFromMouse(mouse: Float)

    protected val trackSize: Float
        get() = if (orientation == Orientation.HORIZONTAL) width else height

    fun getDragBarOrientation(): Orientation = orientation

    private fun updateFromPointer(event: MouseEvent) {
        val point = localPointer(event.x, event.y) ?: return
        updateTargetFromMouse(if (orientation == Orientation.HORIZONTAL) point.x.toFloat() else point.y.toFloat())
    }

    internal override fun cancelPointer() {
        isDragging = false
        super.cancelPointer()
    }

    override fun onMousePressed(event: MouseEvent) {
        if (isMouseOver(event.x, event.y) && event.button == InputConstants.MOUSE_BUTTON_LEFT) {
            isDragging = true
            dragOffset = thumbSize / 2f
            updateFromPointer(event)
            event.consume()
        }
    }

    override fun onMouseReleased(event: MouseEvent) {
        isDragging = false
        super.onMouseReleased(event)
    }

    override fun onMouseDragged(event: MouseEvent) {
        if (isDragging && event.button == InputConstants.MOUSE_BUTTON_LEFT) {
            updateFromPointer(event)
            event.consume()
        }
    }

    fun setThumbColor(color: Int): DragBarWidget {
        if (thumbColor != color) {
            thumbColor = color
            invalidate()
        }
        return this
    }

    fun setTrackColor(color: Int): DragBarWidget {
        if (trackColor != color) {
            trackColor = color
            invalidate()
        }
        return this
    }

    fun setShowBackground(show: Boolean): DragBarWidget {
        if (isShowBackground != show) {
            isShowBackground = show
            invalidate()
        }
        return this
    }

    override fun canFocus(): Boolean {
        return true
    }
}
