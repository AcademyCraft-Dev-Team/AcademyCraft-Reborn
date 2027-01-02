package org.academy.api.client.gui.screen

import org.academy.api.client.gui.event.ScrollEvent
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import org.academy.api.client.gui.event.CharTypedEvent
import org.academy.api.client.gui.event.EventType
import org.academy.api.client.gui.event.InputEvent
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.imgui.ImGuiUtilApi
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.event.KeyEvent as UiKeyEvent

interface ScreenUiHost : RenderRoot {
    val screenUi: ScreenUi

    override val root: FrameLayoutWidget
        get() = screenUi.root

    override val rootGeneration: Long
        get() = screenUi.generation
}

class ScreenUi(val root: FrameLayoutWidget = FrameLayoutWidget()) {
    internal var generation = 0L
        private set
    private val presses = mutableMapOf<Int, Long>()

    fun rebuild(build: FrameLayoutWidget.() -> Unit) {
        ImGuiUtilApi.clearEventsQueue()
        generation++
        try {
            root.cancelPointerCapture()
            root.clearChildren()
            root.name = "root"
            root.build()
            if (!root.isAttached()) root.dispatchAttached()
        } catch (failure: Throwable) {
            runCatching { detach() }.onFailure(failure::addSuppressed)
            runCatching { root.clearChildren() }.onFailure(failure::addSuppressed)
            throw failure
        }
    }

    fun detach() {
        presses.clear()
        if (root.isAttached()) root.dispatchDetached()
    }

    private fun dispatch(event: InputEvent): Boolean {
        if (!root.isAttached()) return false
        root.dispatchEvent(event)
        return event.isConsumed
    }

    private fun mouseCaptured(): Boolean {
        if (!ImGuiUtilApi.wantCaptureMouse()) return false
        if (presses.isNotEmpty()) root.cancelPointerCapture()
        return true
    }

    fun mouseMoved(x: Double, y: Double): Boolean =
        mouseCaptured() || dispatch(MouseEvent.createMoveEvent(x, y))

    fun mouseScrolled(x: Double, y: Double, delta: Double): Boolean =
        mouseCaptured() || dispatch(ScrollEvent(x, y, delta))

    fun mouseClicked(event: MouseButtonEvent): Boolean {
        val button = event.button()
        presses.remove(button)
        if (mouseCaptured()) return true
        val before = generation
        if (!dispatch(MouseEvent.createPressEvent(event.x(), event.y(), button))) return false
        if (root.isAttached()) presses[button] = before
        return true
    }

    fun mouseDragged(event: MouseButtonEvent, dx: Double, dy: Double): Boolean {
        if (mouseCaptured()) return true
        val owner = presses[event.button()] ?: return false
        if (owner == generation) dispatch(MouseEvent.createDragEvent(event.x(), event.y(), event.button(), dx, dy))
        return true
    }

    fun mouseReleased(event: MouseButtonEvent): Boolean {
        val captured = mouseCaptured()
        val owner = presses.remove(event.button()) ?: return captured
        if (!captured && owner == generation) dispatch(
            MouseEvent.createReleaseEvent(
                event.x(),
                event.y(),
                event.button()
            )
        )
        return true
    }

    fun keyPressed(event: KeyEvent): Boolean =
        ImGuiUtilApi.wantCaptureKeyboard() ||
                dispatch(UiKeyEvent(EventType.KEY_PRESSED, event.key(), event.scancode(), event.modifiers()))

    fun keyReleased(event: KeyEvent): Boolean =
        ImGuiUtilApi.wantCaptureKeyboard() ||
                dispatch(UiKeyEvent(EventType.KEY_RELEASED, event.key(), event.scancode(), event.modifiers()))

    fun charTyped(event: CharacterEvent): Boolean =
        ImGuiUtilApi.wantCaptureKeyboard() || dispatch(CharTypedEvent(event.codepoint()))
}
