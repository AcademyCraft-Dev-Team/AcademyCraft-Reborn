package org.academy.desktop.platform

import com.mojang.blaze3d.pipeline.RenderTarget
import org.lwjgl.glfw.Callbacks
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL32C.*

class DesktopWindow(
    title: String,
    initialWidth: Int,
    initialHeight: Int,
) : AutoCloseable {
    val handle: Long
    var width = initialWidth.coerceAtLeast(MIN_WIDTH)
        private set
    var height = initialHeight.coerceAtLeast(MIN_HEIGHT)
        private set
    var framebufferWidth = width
        private set
    var framebufferHeight = height
        private set
    private var closed = false
    val shouldClose get() = glfwWindowShouldClose(handle)
    val isIconified get() = glfwGetWindowAttrib(handle, GLFW_ICONIFIED) != 0

    init {
        glfwDefaultWindowHints()
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3)
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3)
        glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE)
        glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GLFW_TRUE)
        glfwWindowHint(GLFW_RESIZABLE, GLFW_TRUE)
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        handle = glfwCreateWindow(width, height, title, 0L, 0L)
        check(handle != 0L) { "Failed to create OpenGL editor window" }
        try {
            glfwSetWindowSizeLimits(handle, MIN_WIDTH, MIN_HEIGHT, GLFW_DONT_CARE, GLFW_DONT_CARE)
            glfwMakeContextCurrent(handle)
            GL.createCapabilities()
            glfwSwapInterval(1)
            val fbWidth = IntArray(1)
            val fbHeight = IntArray(1)
            glfwGetFramebufferSize(handle, fbWidth, fbHeight)
            framebufferWidth = fbWidth[0].coerceAtLeast(1)
            framebufferHeight = fbHeight[0].coerceAtLeast(1)
            glfwSetWindowSizeCallback(handle) { _, w, h ->
                width = w.coerceAtLeast(1)
                height = h.coerceAtLeast(1)
            }
            glfwSetFramebufferSizeCallback(handle) { _, w, h ->
                if (w > 0 && h > 0) {
                    framebufferWidth = w
                    framebufferHeight = h
                }
            }
        } catch (failure: Throwable) {
            runCatching { close() }.onFailure(failure::addSuppressed)
            throw failure
        }
    }

    fun present(target: RenderTarget) {
        glBindFramebuffer(GL_READ_FRAMEBUFFER, target.frameBufferId)
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, 0)
        glBlitFramebuffer(
            0, 0, target.width, target.height,
            0, 0, framebufferWidth, framebufferHeight,
            GL_COLOR_BUFFER_BIT, GL_NEAREST
        )
        glBindFramebuffer(GL_READ_FRAMEBUFFER, 0)
        glfwSwapBuffers(handle)
    }

    override fun close() {
        if (closed) return
        closed = true
        try {
            Callbacks.glfwFreeCallbacks(handle)
        } finally {
            glfwDestroyWindow(handle)
        }
    }

    private companion object {
        const val MIN_WIDTH = 320
        const val MIN_HEIGHT = 240
    }
}
