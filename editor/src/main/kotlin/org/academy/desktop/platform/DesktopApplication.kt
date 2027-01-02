package org.academy.desktop.platform

import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.SharedConstants
import net.minecraft.Util
import org.academy.api.client.gui.environment.UiDeviceResources
import com.google.common.io.Closer
import java.io.Closeable
import org.academy.api.client.gui.text.font.FontRepository
import org.academy.api.client.render.Render
import org.academy.api.client.render.gpu.Graphics
import org.lwjgl.glfw.GLFW.*
import org.slf4j.LoggerFactory

object DesktopApplication {
    private val LOGGER = LoggerFactory.getLogger(DesktopApplication::class.java)
    private const val NANOS_PER_TICK = 50_000_000L

    fun run(app: EditorApp, environment: DesktopEnvironment) = run(environment) { app }

    fun run(environment: DesktopEnvironment, createApp: () -> EditorApp) {
        SharedConstants.tryDetectVersion()
        RenderSystem.initRenderThread()
        RenderSystem.beginInitialization()
        Util.timeSource = RenderSystem.initBackendSystem()
        ClasspathShaderSource.sourceDir = modResources(environment.workingDir)
        Closer.create().use { platform ->
            platform.register(Closeable { glfwTerminate() })
            UiDeviceResources(environment).use {
                val app = createApp()
                Closeable(app::onDispose).use {
                    val window = DesktopWindow(app.title, environment.physicalWidth, environment.physicalHeight)
                    platform.register(Closeable(window::close))
                    RenderSystem.initRenderer(0, false)
                    RenderSystem.finishInitialization()
                    platform.register(Closeable(ClasspathShaderSource::close))
                    platform.register(Closeable(Graphics::close))
                    platform.register(Closeable(Render.Buffers::close))
                    platform.register(environment.textures)
                    DesktopUiHost(app, environment).use { host ->
                        host.bind(window)
                        reloadShaderPipelines()
                        Render.Buffers.init()
                        initFonts()
                        glfwShowWindow(window.handle)
                        runLoop(app, window, host)
                    }
                }
            }
        }
    }

    private fun runLoop(app: EditorApp, window: DesktopWindow, host: DesktopUiHost) {
        var lastNanos = Util.getNanos()
        var lastTitle = app.title
        while (!window.shouldClose && !app.quitRequested()) {
            if (window.isIconified) {
                glfwWaitEventsTimeout(0.1)
                continue
            }
            glfwPollEvents()
            if (window.shouldClose) break
            val now = Util.getNanos()
            val partialTick = ((now - lastNanos).toFloat() / NANOS_PER_TICK).coerceIn(0f, 1f)
            lastNanos = now
            if (app.title != lastTitle) {
                lastTitle = app.title
                glfwSetWindowTitle(window.handle, lastTitle)
            }
            host.frame(partialTick)
            Graphics.getDevice().createCommandEncoder().submit()
            host.target?.let(window::present)
            Render.Buffers.getResourcePool().endFrame()
        }
    }

    fun reloadShaderPipelines() {
        ClasspathShaderSource.close()
        val device = Graphics.getDevice()
        val needed = listOf(
            Render.RenderPipelines.POS_COLOR,
            Render.RenderPipelines.IMAGE,
            Render.RenderPipelines.IMAGE_PREMULTIPLIED_ALPHA,
            Render.RenderPipelines.IMAGE_CIRCLE,
            Render.RenderPipelines.IMAGE_MONOCHROME,
            Render.RenderPipelines.MSDF_TEXT,
            Render.RenderPipelines.SDF_SHARP_MARGIN,
            Render.RenderPipelines.SKILL_PROGRESS,
            Render.RenderPipelines.IMGUI,
        )
        for (pipeline in needed) {
            try {
                device.compilePipeline(pipeline, ClasspathShaderSource, Runnable::run).join().finishCompile()
            } catch (e: Exception) {
                LOGGER.warn("Failed to precompile pipeline {}", pipeline.location, e)
            }
        }
    }

    private fun initFonts() {
        try {
            FontRepository.loadFont(FontRepository.DEFAULT_FONT_ID)
            val cjkFont = FontRepository.DEFAULT_FONT_ID.withPath("fonts/wqy-microhei-modified.ttf")
            FontRepository.loadFont(cjkFont)
            FontRepository.setFontSearchOrder(listOf(FontRepository.DEFAULT_FONT_ID, cjkFont))
        } catch (e: Exception) {
            LOGGER.warn("Failed to initialize fonts", e)
        }
    }
}
