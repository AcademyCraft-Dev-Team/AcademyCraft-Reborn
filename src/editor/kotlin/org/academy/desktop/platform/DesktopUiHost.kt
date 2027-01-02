package org.academy.desktop.platform

import com.google.common.io.Closer
import com.mojang.blaze3d.GpuFormat
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.platform.Window
import com.mojang.blaze3d.platform.WindowEventHandler
import org.academy.api.client.gui.event.*
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.widget.WidgetContainer
import org.academy.internal.client.gui.imgui.ImGuiBackend
import org.lwjgl.glfw.GLFW
import java.io.Closeable

class DesktopUiHost(
    private val app: EditorApp,
    private val environment: DesktopEnvironment,
) : WindowEventHandler, AutoCloseable {

    // The host is the WindowEventHandler and therefore exists before the window's GPU device.
    // UiContext allocates GPU projection buffers; defer it until the first frame after initRenderer.
    private val uiContextDelegate = lazy { UiContext() }
    private val uiContext by uiContextDelegate
    private var window: Window? = null
    var target: TextureTarget? = null
        private set

    private val session = DesktopUiSession(app, environment)
    val root: WidgetContainer get() = session.root
    val drawable: Boolean get() = session.drawable

    private var imGuiBackend: ImGuiBackend? = null

    val imgui: ImGuiBackend?
        get() = imGuiBackend

    private var ctrlDown = false
    private var closed = false
    private var focused = true
    private var minimized = false
    private val cursorX = DoubleArray(1)
    private val cursorY = DoubleArray(1)
    var surfaceNeedsReconfigure = false

    fun bind(window: Window) {
        this.window = window
        environment.clipboardGetter = { GLFW.glfwGetClipboardString(window.handle()) ?: "" }
        environment.clipboardSetter = { text -> GLFW.glfwSetClipboardString(window.handle(), text) }
        GLFW.glfwSetCursorPosCallback(window.handle()) { _, x, y -> session.move(x, y) }
        GLFW.glfwSetMouseButtonCallback(window.handle()) { handle, button, action, _ ->
            GLFW.glfwGetCursorPos(handle, cursorX, cursorY)
            session.button(cursorX[0], cursorY[0], button, action == GLFW.GLFW_PRESS)
        }
        GLFW.glfwSetScrollCallback(window.handle()) { handle, x, y ->
            GLFW.glfwGetCursorPos(handle, cursorX, cursorY)
            session.scroll(cursorX[0], cursorY[0], y, x, ctrlDown)
        }
        GLFW.glfwSetKeyCallback(window.handle()) { _, key, scancode, action, mods ->
            onKey(
                key,
                scancode,
                action,
                mods
            )
        }
        GLFW.glfwSetCharCallback(window.handle()) { _, codepoint -> onChar(codepoint) }
        framebufferSizeChanged()
        applyResize()
        if (app.usesImGui) {
            imGuiBackend = ImGuiBackend(
                window.handle()
            ).also { it.init() }
            environment.imguiBackend = imGuiBackend
        }
    }

    fun pollEvents() {
        RenderSystem.pollEvents()
        val window = window ?: return
        if (focused != window.isFocused) {
            focused = window.isFocused
            if (!focused) ctrlDown = false
            session.focus(focused)
        }
        if (minimized != (window.isMinimized || window.isIconified)) framebufferSizeChanged()
        applyResize()
    }

    override fun framebufferSizeChanged() {
        val window = window ?: return
        minimized = window.isMinimized || window.isIconified
        session.resize(window.screenWidth, window.screenHeight, if (minimized) 0 else window.width, window.height)
    }

    override fun resizeGui() = framebufferSizeChanged()

    override fun cursorEntered() {
    }

    private fun applyResize() {
        if (!session.applyResize()) return
        surfaceNeedsReconfigure = true
        val previous = target
        target = TextureTarget(
            "Editor", environment.physicalWidth, environment.physicalHeight, true, GpuFormat.RGBA8_UNORM
        )
        previous?.let { UiContext.retire(it::destroyBuffers) }
    }

    fun frame(partialTick: Float, presentable: Boolean) {
        environment.frameDeltaTicks = partialTick
        environment.drainMainThreadTasks()
        environment.drainRenderThreadTasks()
        UiFrame.onFrame()
        RenderSystem.executePendingTasks()
        app.onFrame(partialTick)
        if (!presentable || !drawable) return
        val target = target ?: return
        uiContext.perform(root, session.mouseX, session.mouseY, partialTick)
        uiContext.upload(target, true)
        app.renderBackground(target)
        imGuiBackend?.render(target) { app.renderImGui() }
    }

    override fun close() {
        if (closed) return
        closed = true
        Closer.create().use { resources ->
            if (uiContextDelegate.isInitialized()) resources.register(Closeable(uiContext::close))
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

    private fun onKey(key: Int, scancode: Int, action: Int, modifiers: Int) {
        ctrlDown = (modifiers and GLFW.GLFW_MOD_CONTROL) != 0
        if (app.onKey(key, action, modifiers)) return
        val type = when (action) {
            GLFW.GLFW_PRESS, GLFW.GLFW_REPEAT -> EventType.KEY_PRESSED
            GLFW.GLFW_RELEASE -> EventType.KEY_RELEASED
            else -> return
        }
        root.dispatchEvent(KeyEvent(type, key, scancode, modifiers))
    }

    private fun onChar(codepoint: Int) {
        root.dispatchEvent(CharTypedEvent(codepoint))
    }
}
