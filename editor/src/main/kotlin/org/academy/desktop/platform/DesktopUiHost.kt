package org.academy.desktop.platform

import com.google.common.io.Closer
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import org.academy.api.client.gui.event.CharTypedEvent
import org.academy.api.client.gui.event.EventType
import org.academy.api.client.gui.event.KeyEvent
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.widget.WidgetContainer
import org.academy.internal.client.gui.imgui.ImGuiBackend
import org.academy.internal.client.gui.imgui.ImGuiImplSdl
import org.lwjgl.sdl.SDLClipboard
import org.lwjgl.sdl.SDLEvents.*
import org.lwjgl.sdl.SDL_Event
import java.io.Closeable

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
    val drawable: Boolean get() = session.drawable

    private var imGuiBackend: ImGuiBackend? = null

    val imgui: ImGuiBackend?
        get() = imGuiBackend

    private val sdlEvent = SDL_Event.malloc()

    private var closed = false
    var surfaceNeedsReconfigure = false

    fun bind(window: DesktopWindow) {
        this.window = window
        environment.clipboardGetter = { SDLClipboard.SDL_GetClipboardText() ?: "" }
        environment.clipboardSetter = { text -> SDLClipboard.SDL_SetClipboardText(text) }
        resize(window)
        applyResize()
        if (app.usesImGui) {
            imGuiBackend = ImGuiBackend(
                window.handle,
                ImGuiImplSdl { false }
            ).also { it.init() }
            environment.imguiBackend = imGuiBackend
        }
    }

    fun pollEvents() {
        val window = window ?: return
        while (SDL_PollEvent(sdlEvent)) {
            if (window.handleEvent(sdlEvent)) resize(window)
            when (sdlEvent.type()) {
                SDL_EVENT_WINDOW_FOCUS_GAINED, SDL_EVENT_WINDOW_FOCUS_LOST -> session.focus(window.isFocused)
                SDL_EVENT_KEY_DOWN, SDL_EVENT_KEY_UP -> onKey(sdlEvent)
                SDL_EVENT_TEXT_INPUT -> onChar(sdlEvent)
                SDL_EVENT_MOUSE_MOTION -> {
                    val motion = sdlEvent.motion()
                    session.move(motion.x().toDouble(), motion.y().toDouble())
                }

                SDL_EVENT_MOUSE_BUTTON_DOWN, SDL_EVENT_MOUSE_BUTTON_UP -> {
                    val button = sdlEvent.button()
                    session.button(
                        button.x().toDouble(), button.y().toDouble(), button.button().toInt() and 0xFF,
                        sdlEvent.type() == SDL_EVENT_MOUSE_BUTTON_DOWN
                    )
                }

                SDL_EVENT_MOUSE_WHEEL -> {
                    val wheel = sdlEvent.wheel()
                    session.scroll(wheel.mouse_x().toDouble(), wheel.mouse_y().toDouble(), wheel.y().toDouble())
                }
            }
            imGuiBackend?.onSdlEvent(sdlEvent)
        }
        applyResize()
    }

    private fun resize(window: DesktopWindow) {
        session.resize(
            window.width,
            window.height,
            if (window.isIconified) 0 else window.framebufferWidth,
            window.framebufferHeight
        )
    }

    private fun applyResize() {
        if (!session.applyResize()) return
        surfaceNeedsReconfigure = true
        target?.let { UiContext.retire(it::destroyBuffers) }
        target = TextureTarget(
            "Editor", environment.physicalWidth, environment.physicalHeight, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT
        )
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
            resources.register(Closeable(sdlEvent::free))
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

    private fun onKey(event: SDL_Event) {
        val key = event.key()
        val action = when {
            event.type() == SDL_EVENT_KEY_UP -> KEY_RELEASE
            key.repeat() -> KEY_REPEAT
            else -> KEY_PRESS
        }
        val modifiers = key.mod().toInt() and 0xFFFF
        if (app.onKey(key.key(), action, modifiers)) return
        val type = when (action) {
            KEY_PRESS, KEY_REPEAT -> EventType.KEY_PRESSED
            KEY_RELEASE -> EventType.KEY_RELEASED
            else -> return
        }
        root.dispatchEvent(KeyEvent(type, key.scancode(), key.key(), modifiers))
    }

    private fun onChar(event: SDL_Event) {
        val text = event.text().textString() ?: return
        if (text.isEmpty()) return
        text.codePoints().toArray().forEach { codepoint -> root.dispatchEvent(CharTypedEvent(codepoint)) }
    }

    private companion object {
        const val KEY_RELEASE = 0
        const val KEY_PRESS = 1
        const val KEY_REPEAT = -1
    }
}
