package org.academy.desktop.platform

import com.google.common.io.Closer
import com.mojang.blaze3d.pipeline.PipelineCache
import com.mojang.blaze3d.platform.NativeLibrariesBootstrap
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.device.*
import net.minecraft.SharedConstants
import net.minecraft.client.PreferredGraphicsApi
import net.minecraft.client.renderer.RenderPassLayouts
import net.minecraft.util.Util
import org.academy.api.client.gui.environment.UiDeviceResources
import org.academy.api.client.gui.text.font.FontRepository
import org.academy.api.client.render.Render
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.io.Closeable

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
        SharedConstants.tryDetectVersion()
        try {
            NativeLibrariesBootstrap.loadLibraries()
        } catch (e: Exception) {
            LOGGER.error("Failed to load native libraries", e)
            return
        }
        RenderSystem.initRenderThread()
        Util.setTimeSource(RenderSystem.initBackendSystem())

        ClasspathShaderSource.sourceDir = modResources(environment.workingDir)

        val (backend, device) = createGraphicsBackend() ?: return
        RenderSystem.trackBackendLibraryForShutdown(backend)
        platform.register(Closeable(RenderSystem::unloadTrackedBackendLibrary))
        var createdWindow: DesktopWindow? = null
        platform.register(Closeable { createdWindow?.close() })
        platform.register(Closeable(RenderSystem::shutdownRenderer))
        RenderSystem.initRenderer(device)

        val window = DesktopWindow(backend, app.title, environment.physicalWidth, environment.physicalHeight)
        createdWindow = window
        val surface = device.createSurface(window.handle, { window.isIconified }, false)
        platform.register(Closeable(surface::close))
        platform.register(Closeable(Render.Buffers::close))
        platform.register(environment.textures)

        DesktopUiHost(app, environment).use { host ->
            host.bind(window)
            precompilePipelines()
            Render.Buffers.init()
            initFonts()
            runLoop(app, host, window, device, surface)
        }
    }

    private fun runLoop(
        app: EditorApp,
        host: DesktopUiHost,
        window: DesktopWindow,
        device: GpuDevice,
        surface: GpuSurface
    ) {
        var lastNanos = Util.getNanos()
        var lastTitle: String? = null
        var surfaceInvalid = false
        while (!window.shouldClose && !app.quitRequested()) {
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

    private fun createGraphicsBackend(): Pair<GpuBackend, GpuDevice>? {
        for (candidate in preferredGraphicsApi().backendsToTry) {
            var libraryLoaded = false
            try {
                candidate.loadLibrary()
                libraryLoaded = true
                val device = candidate.createDevice(
                    "AcademyCraft Editor", SharedConstants.getCurrentVersion().dataVersion().version(),
                    GpuDebugOptions(0, false, false, false, false)
                )
                LOGGER.info("Using graphics backend {}", candidate.name)
                return candidate to device
            } catch (e: Exception) {
                LOGGER.warn("Failed to create graphics backend {}", candidate.name, e)
                if (libraryLoaded) {
                    try {
                        candidate.unloadLibrary()
                    } catch (cleanup: Exception) {
                        LOGGER.warn("Failed to unload graphics backend {}", candidate.name, cleanup)
                    }
                }
            }
        }
        LOGGER.error("No supported graphics backend available")
        return null
    }

    private fun preferredGraphicsApi(): PreferredGraphicsApi {
        val requested = System.getProperty("academy.desktop.graphicsBackend") ?: return PreferredGraphicsApi.DEFAULT
        return PreferredGraphicsApi.entries
            .firstOrNull { it.serializedName.equals(requested, ignoreCase = true) }
            ?: PreferredGraphicsApi.DEFAULT
    }

    fun reloadShaderPipelines() {
        if (RenderSystem.tryGetDevice() == null) return
        val cache = PipelineCache(RenderSystem.getPipelineBuilder(), ClasspathShaderSource)
        val old = RenderSystem.setCurrentPipelineCache(cache)
        old?.close()
        LOGGER.info("Shader pipeline cache reloaded")
    }

    private fun configureSurface(surface: GpuSurface, window: DesktopWindow) {
        val presentMode = GpuSurface.PresentMode.getSupportedVsyncMode(surface.supportedPresentModes(), true)
        surface.configure(
            GpuSurface.Configuration(window.framebufferWidth, window.framebufferHeight, presentMode)
        )
    }

    private fun precompilePipelines() {
        val cache = PipelineCache(RenderSystem.getPipelineBuilder(), ClasspathShaderSource)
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
                cache.get(pipeline, RenderPassLayouts.COLOR_ONLY.subpass(0))
            } catch (e: Exception) {
                LOGGER.warn("Failed to precompile pipeline {}", pipeline.location, e)
            }
        }
        RenderSystem.setCurrentPipelineCache(cache)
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
