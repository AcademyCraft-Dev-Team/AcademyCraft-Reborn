package org.academy.desktop.platform

import com.google.common.io.Closer
import com.mojang.blaze3d.opengl.GlBackend
import com.mojang.blaze3d.platform.DisplayData
import com.mojang.blaze3d.platform.MonitorManager
import com.mojang.blaze3d.platform.Window
import com.mojang.blaze3d.shaders.GpuDebugOptions
import com.mojang.blaze3d.systems.GpuDevice
import com.mojang.blaze3d.systems.GpuSurface
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.systems.SurfaceException
import net.minecraft.util.Util
import org.academy.api.client.gui.environment.UiDeviceResources
import org.academy.api.client.gui.text.font.FontRepository
import org.academy.api.client.render.Render
import org.lwjgl.glfw.GLFW
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.io.Closeable
import java.util.*

object DesktopApplication {
    private val LOGGER: Logger = LoggerFactory.getLogger(DesktopApplication::class.java)

    private const val NANOS_PER_TICK = 50_000_000L

    fun run(app: EditorApp, environment: DesktopEnvironment) = run(environment) { app }

    fun run(environment: DesktopEnvironment, createApp: () -> EditorApp) {
        Closer.create().use { platform ->
            UiDeviceResources(environment).use {
                val app = createApp()
                Closeable(app::onDispose).use {
                    start(app, environment, platform)
                }
            }
        }
    }

    private fun start(app: EditorApp, environment: DesktopEnvironment, platform: Closer) {
        RenderSystem.initRenderThread()
        Util.setTimeSource(RenderSystem.initBackendSystem())

        ClasspathShaderSource.sourceDir = modResources(environment.workingDir)

        GLFW.glfwDefaultWindowHints()
        GLFW.glfwWindowHint(131088, GLFW.GLFW_TRUE)

        DesktopUiHost(app, environment).use { host ->
            val window = Window(
                host,
                DisplayData(
                    environment.physicalWidth,
                    environment.physicalHeight,
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    false
                ),
                null,
                false,
                app.title,
                MonitorManager(),
                GlBackend()
            )

            platform.register(Closeable(window::close))
            val device = window.backend().createDevice(
                window.handle(),
                ClasspathShaderSource::read,
                GpuDebugOptions(0, false, false, false)
            ) { }
            RenderSystem.initRenderer(device)
            platform.register(Closeable(RenderSystem::shutdownRenderer))
            val surface = device.createSurface(window.handle())
            platform.register(Closeable(surface::close))
            platform.register(Closeable(Render.Buffers::close))
            platform.register(environment.textures)
            host.bind(window)
            precompilePipelines(device)
            Render.Buffers.init()
            initFonts()
            GLFW.glfwShowWindow(window.handle())
            runLoop(app, host, window, device, surface)
        }
    }

    private fun runLoop(
        app: EditorApp,
        host: DesktopUiHost,
        window: Window,
        device: GpuDevice,
        surface: GpuSurface
    ) {
        var lastNanos = Util.getNanos()
        var lastTitle: String? = null
        var surfaceInvalid = false
        while (!window.shouldClose() && !app.quitRequested()) {
            val now = Util.getNanos()
            val partialTick = ((now - lastNanos).toFloat() / NANOS_PER_TICK).coerceIn(0f, 1f)
            lastNanos = now

            if (app.title != lastTitle) {
                lastTitle = app.title
                window.setTitle(app.title)
            }

            host.pollEvents()

            if (host.surfaceNeedsReconfigure && host.drawable) {
                try {
                    configureSurface(surface, window)
                    surfaceInvalid = false
                    host.surfaceNeedsReconfigure = false
                } catch (e: SurfaceException) {
                    LOGGER.warn("Couldn't reconfigure surface", e)
                    surfaceInvalid = true
                }
            }

            val presentable = host.drawable && !surfaceInvalid
            host.frame(partialTick, presentable)
            val color = if (presentable) host.target?.colorTextureView else null
            if (color != null) {
                try {
                    surface.acquireNextTexture()
                } catch (e: SurfaceException) {
                    LOGGER.warn("Couldn't acquire surface texture", e)
                    surfaceInvalid = true
                    host.surfaceNeedsReconfigure = true
                }
                if (surface.isAcquired) surface.blitFromTexture(device.createCommandEncoder(), color)
            }
            device.createCommandEncoder().submit()
            if (surface.isAcquired) {
                surface.present()
            }
        }
    }

    private fun configureSurface(surface: GpuSurface, window: Window) {
        val presentMode = GpuSurface.PresentMode.getSupportedVsyncMode(surface.supportedPresentModes(), true)
        surface.configure(GpuSurface.Configuration(window.width, window.height, presentMode))
    }

    private fun precompilePipelines(device: GpuDevice) {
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
                device.precompilePipeline(pipeline, ClasspathShaderSource::read)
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
