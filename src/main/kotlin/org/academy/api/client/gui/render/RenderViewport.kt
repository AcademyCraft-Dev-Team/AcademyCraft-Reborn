package org.academy.api.client.gui.render

import kotlin.math.ceil
import kotlin.math.floor

data class PixelBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
    val isEmpty get() = width <= 0 || height <= 0
}

class RenderViewport(val width: Int, val height: Int, val logicalWidth: Float, val logicalHeight: Float) {
    private val scaleX = width.toDouble() / logicalWidth
    private val scaleY = height.toDouble() / logicalHeight
    internal val guiScale get() = scaleX.toFloat()

    init {
        require(width > 0 && height > 0 && logicalWidth > 0f && logicalHeight > 0f)
    }

    fun pixels(clip: ScissorRect): PixelBox {
        if (clip.isEmpty) return PixelBox(0, 0, 0, 0)
        return PixelBox(
            floor(clip.left * scaleX).toInt().coerceIn(0, width),
            floor(clip.top * scaleY).toInt().coerceIn(0, height),
            ceil(clip.right * scaleX).toInt().coerceIn(0, width),
            ceil(clip.bottom * scaleY).toInt().coerceIn(0, height)
        )
    }

    internal fun mayDraw(clip: ScissorRect, bounds: ScissorRect?): Boolean {
        val box = pixels(clip)
        if (box.isEmpty) return false
        if (bounds == null) return true
        return !bounds.isEmpty && bounds.left * scaleX < box.right && bounds.right * scaleX > box.left &&
                bounds.top * scaleY < box.bottom && bounds.bottom * scaleY > box.top
    }

    internal fun logicalY(pixel: Int): Double = pixel / scaleY

    companion object {
        internal val UNBOUNDED = RenderViewport(1 shl 30, 1 shl 30, (1 shl 30).toFloat(), (1 shl 30).toFloat())
    }
}
