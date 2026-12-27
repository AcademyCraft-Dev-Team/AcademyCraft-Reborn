package org.academy.desktop.platform

import com.mojang.blaze3d.pipeline.TextureTarget
import org.academy.api.client.render.gpu.Graphics
import org.academy.api.client.gui.event.CharTypedEvent
import org.academy.api.client.gui.event.EventType
import org.academy.api.client.gui.event.KeyEvent
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.widget.WidgetContainer
import org.academy.internal.client.gui.imgui.ImGuiBackend
import org.lwjgl.glfw.GLFW

class DesktopUiHost(
    private val app: EditorApp,
    private val environment: DesktopEnvironment,
) {

    private val uiContext = UiContext()
    private var window: DesktopWindow? = null
    var target: TextureTarget? = null
        private set

    val root: WidgetContainer = app.createRoot()

    private var imGuiBackend: ImGuiBackend? = null

    val imgui: ImGuiBackend?
        get() = imGuiBackend

    private var mouseX = 0.0
    private var mouseY = 0.0
    private val pressedButtons = HashSet<Int>()
    private var autoTuned = false

    init {
        if (!root.isAttached()) root.dispatchAttached()
    }

    fun bind(window: DesktopWindow) {
        this.window = window
        val handle = window.handle
        environment.clipboardGetter = { GLFW.glfwGetClipboardString(handle) ?: "" }
        environment.clipboardSetter = { text -> GLFW.glfwSetClipboardString(handle, text) }
        GLFW.glfwSetCursorPosCallback(handle) { _, x, y -> onCursorPos(x, y) }
        GLFW.glfwSetMouseButtonCallback(handle) { _, button, action, _ -> onMouseButton(button, action) }
        GLFW.glfwSetScrollCallback(handle) { _, _, y -> onScroll(y) }
        GLFW.glfwSetKeyCallback(handle) { _, key, scancode, action, mods -> onKey(key, scancode, action, mods) }
        GLFW.glfwSetCharCallback(handle) { _, codepoint -> root.dispatchEvent(CharTypedEvent(codepoint)) }
        framebufferSizeChanged()
        if (app.usesImGui) {
            imGuiBackend = ImGuiBackend(handle).also { it.init() }
            environment.imguiBackend = imGuiBackend
        }
    }

    private fun createTarget() {
        target?.destroyBuffers()
        target = Graphics.target("Editor", environment.physicalWidth, environment.physicalHeight, true)
    }

    fun frame(partialTick: Float) {
        val w = window ?: return
        if (w.framebufferWidth != environment.physicalWidth || w.framebufferHeight != environment.physicalHeight) {
            framebufferSizeChanged()
        }
        environment.frameDeltaTicks = partialTick
        environment.drainMainThreadTasks()
        environment.drainRenderThreadTasks()
        UiFrame.onFrame()
        app.onFrame(partialTick)
        uiContext.perform(root, mouseX, mouseY, partialTick)
        uiContext.upload(target!!, true)
        app.renderBackground(target!!)
        imGuiBackend?.render(target!!) { app.renderImGui() }
    }

    fun close() {
        imGuiBackend?.dispose()
        imGuiBackend = null
        target?.destroyBuffers()
        target = null
        uiContext.close()
        environment.imguiBackend = null
    }

    private fun framebufferSizeChanged() {
        val w = window ?: return
        environment.physicalWidth = w.framebufferWidth
        environment.physicalHeight = w.framebufferHeight
        if (!autoTuned) {
            autoTuned = true
            environment.guiScale = (w.framebufferWidth / TARGET_LOGICAL_WIDTH).coerceIn(0.75f, 4f)
        }
        createTarget()
        root.requestLayout()
        app.onResize(environment.guiScaledWidth, environment.guiScaledHeight)
    }

    private fun onCursorPos(x: Double, y: Double) {
        val w = window ?: return
        val gx = x * w.framebufferWidth / w.width / environment.guiScale
        val gy = y * w.framebufferHeight / w.height / environment.guiScale
        val dx = gx - mouseX
        val dy = gy - mouseY
        mouseX = gx
        mouseY = gy
        val event = if (pressedButtons.isNotEmpty()) {
            val button = pressedButtons.first()
            MouseEvent.createDragEvent(gx, gy, button, dx, dy)
        } else {
            MouseEvent.createMoveEvent(gx, gy)
        }
        root.dispatchEvent(event)
    }

    private fun onMouseButton(button: Int, action: Int) {
        if (action == GLFW.GLFW_PRESS) {
            pressedButtons.add(button)
            root.dispatchEvent(MouseEvent.createPressEvent(mouseX, mouseY, button))
        } else {
            pressedButtons.remove(button)
            root.dispatchEvent(MouseEvent.createReleaseEvent(mouseX, mouseY, button))
        }
    }

    private fun onScroll(y: Double) {
        root.dispatchEvent(MouseEvent.createScrollEvent(mouseX, mouseY, y))
    }

    private fun onKey(key: Int, scancode: Int, action: Int, modifiers: Int) {
        if (app.onKey(key, action, modifiers)) return
        val type = when (action) {
            GLFW.GLFW_PRESS, GLFW.GLFW_REPEAT -> EventType.KEY_PRESSED
            GLFW.GLFW_RELEASE -> EventType.KEY_RELEASED
            else -> return
        }
        root.dispatchEvent(KeyEvent(type, key, scancode, modifiers))
    }

    private companion object {
        const val TARGET_LOGICAL_WIDTH = 720f
    }
}
