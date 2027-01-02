package org.academy.api.client.gui.screen

internal data class InventoryGeometry(val height: Float, val translation: Float) {
    val scale = height / 187f
    val top = -22f + translation
    val visible get() = scale > 0f && scale.isFinite() && translation.isFinite()

    fun project(y: Float): Float = top + (y + 22f) * scale

    fun unproject(y: Double): Double? = if (visible) (y - top) / scale - 22.0 else null

    fun contains(x: Double, y: Double, width: Int): Boolean =
        visible && x >= 0 && x < width && y >= top && y < top + height
}

internal class InventoryGestures {
    enum class Owner { WIDGET, MENU }

    private var generation = 0L
    private val buttons = mutableMapOf<Int, Owner>()

    fun cancel() {
        generation++
        buttons.clear()
    }

    fun press(button: Int, enabled: Boolean, widget: () -> Boolean, menu: () -> Boolean): Boolean {
        val before = generation
        buttons.remove(button)
        val consumed = widget()
        if (before != generation) return true
        if (consumed) {
            buttons[button] = Owner.WIDGET
            return true
        }
        if (!enabled) return false
        val handled = menu()
        if (handled && before == generation) buttons[button] = Owner.MENU
        return handled
    }

    fun owner(button: Int, release: Boolean): Owner? = if (release) buttons.remove(button) else buttons[button]
}
