package org.academy.desktop.platform

import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.event.ScrollEvent

class DesktopUiSession(private val app: EditorApp, private val environment: DesktopEnvironment) :
    AutoCloseable {
    val root = app.createRoot().also { tree ->
        if (!tree.isAttached()) {
            try {
                tree.dispatchAttached()
            } catch (failure: Throwable) {
                runCatching { tree.dispatchDetached() }.onFailure(failure::addSuppressed)
                throw failure
            }
        }
    }
    var mouseX = 0.0
        private set
    var mouseY = 0.0
        private set
    private var windowWidth = 0
    private var windowHeight = 0
    private var focused = true
    private var pendingResize = false
    private var pressedButton = -1
    var drawable = false
        private set

    fun resize(width: Int, height: Int, pixelWidth: Int, pixelHeight: Int) {
        cancelPointer()
        windowWidth = width
        windowHeight = height
        drawable = width > 0 && height > 0 && pixelWidth > 0 && pixelHeight > 0
        if (drawable) environment.resize(pixelWidth, pixelHeight)
        pendingResize = drawable
    }

    fun applyResize(): Boolean {
        if (!pendingResize) return false
        pendingResize = false
        root.requestLayout()
        app.onResize(environment.guiScaledWidth, environment.guiScaledHeight)
        return true
    }

    fun focus(value: Boolean) {
        focused = value
        if (!value) {
            cancelPointer()
            root.focusedChild = null
        }
    }

    private fun cancelPointer() {
        pressedButton = -1
        mouseX = 0.0
        mouseY = 0.0
        root.cancelPointerCapture()
    }

    private fun position(x: Double, y: Double): Boolean {
        if (!drawable || !focused) return false
        mouseX = x * environment.guiScaledWidth / windowWidth
        mouseY = y * environment.guiScaledHeight / windowHeight
        return true
    }

    fun move(x: Double, y: Double) {
        val fromX = mouseX
        val fromY = mouseY
        if (!position(x, y)) return
        val event = if (pressedButton >= 0) {
            MouseEvent.createDragEvent(mouseX, mouseY, pressedButton, mouseX - fromX, mouseY - fromY)
        } else {
            MouseEvent.createMoveEvent(mouseX, mouseY)
        }
        root.dispatchEvent(event)
    }

    fun button(x: Double, y: Double, button: Int, down: Boolean) {
        if (!position(x, y)) return
        if (down && pressedButton < 0) {
            pressedButton = button
            root.dispatchEvent(MouseEvent.createPressEvent(mouseX, mouseY, button))
        } else if (!down && pressedButton == button) {
            pressedButton = -1
            root.dispatchEvent(MouseEvent.createReleaseEvent(mouseX, mouseY, button))
        }
    }

    fun scroll(x: Double, y: Double, delta: Double, horizontal: Double = 0.0, ctrlDown: Boolean = false) {
        if (position(x, y)) root.dispatchEvent(ScrollEvent(mouseX, mouseY, delta, horizontal, ctrlDown))
    }

    override fun close() {
        if (root.isAttached()) root.dispatchDetached()
    }
}
