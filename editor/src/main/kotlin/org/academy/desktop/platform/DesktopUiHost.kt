package org.academy.desktop.platform

import com.mojang.blaze3d.pipeline.TextureTarget
import org.academy.api.client.render.gpu.Graphics
import org.academy.api.client.gui.event.CharTypedEvent
import org.academy.api.client.gui.event.EventType
import org.academy.api.client.gui.event.KeyEvent
import com.google.common.io.Closer
import java.io.Closeable
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.widget.WidgetContainer
import org.academy.internal.client.gui.imgui.ImGuiBackend
import org.lwjgl.glfw.GLFW

class DesktopUiHost(
    private val app: EditorApp,
    private val environment: DesktopEnvironment,
) : AutoCloseable {

    private val uiContext = UiContext()
    private var window: DesktopWindow? = null
    var target: TextureTarget? = null
        private set

    private val session = DesktopUiSession(app, environment)
    val root: WidgetContainer get() = session.root

    private var imGuiBackend: ImGuiBackend? = null

    val imgui: ImGuiBackend?
        get() = imGuiBackend

    private var cursorX = 0.0
    private var cursorY = 0.0
    private var windowWidth = 0
    private var windowHeight = 0
    private var closed = false

    fun bind(window: DesktopWindow) {
        this.window = window
        val handle = window.handle
        environment.clipboardGetter = { GLFW.glfwGetClipboardString(handle) ?: "" }
        environment.clipboardSetter = { text -> GLFW.glfwSetClipboardString(handle, text) }
        GLFW.glfwSetWindowFocusCallback(handle) { _, focused -> session.focus(focused) }
        GLFW.glfwSetCursorPosCallback(handle) { _, x, y ->
            cursorX = x
            cursorY = y
            session.move(x, y)
        }
        GLFW.glfwSetMouseButtonCallback(handle) { _, button, action, _ -> session.button(cursorX, cursorY, button, action == GLFW.GLFW_PRESS) }
        GLFW.glfwSetScrollCallback(handle) { _, _, y -> session.scroll(cursorX, cursorY, y) }
        GLFW.glfwSetKeyCallback(handle) { _, key, scancode, action, mods -> onKey(key, scancode, action, mods) }
        GLFW.glfwSetCharCallback(handle) { _, codepoint -> root.dispatchEvent(CharTypedEvent(codepoint)) }
        framebufferSizeChanged()
        if (app.usesImGui) {
            imGuiBackend = ImGuiBackend(handle).also { it.init() }
            environment.imguiBackend = imGuiBackend
        }
    }

    private fun createTarget() {
        target?.let { UiContext.retire(it::destroyBuffers) }
        target = Graphics.target("Editor", environment.physicalWidth, environment.physicalHeight, true)
    }

    fun frame(partialTick: Float) {
        val w = window ?: return
        if (w.width != windowWidth || w.height != windowHeight ||
            w.framebufferWidth != environment.physicalWidth || w.framebufferHeight != environment.physicalHeight) {
            framebufferSizeChanged()
        }
        environment.frameDeltaTicks = partialTick
        environment.drainMainThreadTasks()
        environment.drainRenderThreadTasks()
        UiFrame.onFrame()
        app.onFrame(partialTick)
        if (!session.drawable) return
        uiContext.perform(root, session.mouseX, session.mouseY, partialTick)
        uiContext.upload(target!!, true)
        app.renderBackground(target!!)
        imGuiBackend?.render(target!!) { app.renderImGui() }
    }

    override fun close() {
        if (closed) return
        closed = true
        Closer.create().use { resources ->
            resources.register(Closeable(uiContext::close))
            target?.let { output -> resources.register(Closeable { UiContext.retire(output::destroyBuffers) }) }
            target = null
            imGuiBackend?.let { resources.register(Closeable(it::dispose)) }
            imGuiBackend = null
            environment.imguiBackend = null
            environment.clipboardGetter = { "" }
            environment.clipboardSetter = {}
            session.close()
        }
    }

    private fun framebufferSizeChanged() {
        val w = window ?: return
        windowWidth = w.width
        windowHeight = w.height
        session.resize(w.width, w.height, w.framebufferWidth, w.framebufferHeight)
        if (session.applyResize()) createTarget()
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
}
