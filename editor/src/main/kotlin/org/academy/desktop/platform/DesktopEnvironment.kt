package org.academy.desktop.platform

import net.minecraft.resources.ResourceLocation
import org.academy.api.client.gui.environment.DynamicUiTextures
import org.academy.api.client.gui.environment.ResolvedTexture
import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.texture.IdentifierTextureSource
import org.academy.api.client.gui.texture.TextureSource
import org.academy.api.client.render.gpu.AddressMode
import org.academy.api.client.render.gpu.FilterMode
import org.academy.api.client.render.gpu.GpuSampler
import org.academy.api.client.render.gpu.GpuTextureView
import org.academy.api.client.render.gpu.Graphics
import org.academy.internal.client.gui.imgui.ImGuiBackend
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentLinkedQueue

class DesktopEnvironment(
    val workingDir: Path,
    initialWidth: Int,
    initialHeight: Int,
    initialGuiScale: Float? = null,
) : UiEnvironment {
    private var autoScale = initialGuiScale == null

    @Volatile
    override var physicalWidth: Int = initialWidth
        internal set

    @Volatile
    override var physicalHeight: Int = initialHeight
        internal set

    @Volatile
    override var guiScale: Float = initialGuiScale ?: 2f
        private set

    internal fun resize(width: Int, height: Int) {
        require(width > 0 && height > 0)
        physicalWidth = width
        physicalHeight = height
        if (autoScale) {
            guiScale = (width / 720f).coerceIn(0.75f, 4f)
            autoScale = false
        }
    }

    private val mainThreadTasks = ConcurrentLinkedQueue<Runnable>()
    private val renderThreadTasks = ConcurrentLinkedQueue<Runnable>()

    private val loopThread: Thread = Thread.currentThread()

    override val guiScaledWidth: Int get() = Math.nextUp(physicalWidth / guiScale).toInt()
    override val guiScaledHeight: Int get() = Math.nextUp(physicalHeight / guiScale).toInt()
    override val gameDirectory: Path get() = workingDir

    override fun runOnMainThread(task: Runnable) {
        mainThreadTasks.add(task)
    }

    override fun runOnRenderThread(task: Runnable) {
        renderThreadTasks.add(task)
    }

    override fun isOnMainThread(): Boolean = Thread.currentThread() === loopThread
    override fun isOnRenderThread(): Boolean = Thread.currentThread() === loopThread

    @Volatile
    var frameDeltaTicks: Float = 1f
        internal set

    override fun frameDeltaTicks(): Float = frameDeltaTicks

    var clipboardGetter: () -> String = { "" }
    var clipboardSetter: (String) -> Unit = {}

    @Volatile
    var imguiBackend: ImGuiBackend? = null

    override fun clipboard(): String = clipboardGetter()
    override fun setClipboard(text: String) {
        clipboardSetter(text)
    }

    fun drainMainThreadTasks() {
        while (true) {
            val task = mainThreadTasks.poll() ?: return
            task.run()
        }
    }

    fun drainRenderThreadTasks() {
        while (true) {
            val task = renderThreadTasks.poll() ?: return
            task.run()
        }
    }

    override fun openResource(namespace: String, path: String): InputStream? {
        val sourceFile = modResources(workingDir)
            .resolve("assets").resolve(namespace).resolve(path)
        if (Files.isRegularFile(sourceFile)) return Files.newInputStream(sourceFile)
        return javaClass.getResourceAsStream("/assets/$namespace/$path")
    }

    override val dynamicTextures = DynamicUiTextures()
    internal val textures = DesktopTextures()

    override fun loadTexture(identifier: ResourceLocation): GpuTextureView {
        dynamicTextures[identifier]?.let { return it.view }
        return textures.load(identifier) { openResource(identifier.namespace, identifier.path) }
    }

    /** 与 `AbstractTexture` 默认采样器一致（REPEAT/REPEAT，NEAREST/LINEAR）。 */
    private val textureSampler: GpuSampler by lazy {
        Graphics.getSamplerCache()
            .getSampler(AddressMode.REPEAT, AddressMode.REPEAT, FilterMode.NEAREST, FilterMode.LINEAR, false)
    }

    override fun resolveTexture(identifier: ResourceLocation): ResolvedTexture =
        ResolvedTexture(loadTexture(identifier), textureSampler)

    override fun createDynamicTextureSource(identifier: ResourceLocation, bytes: ByteArray): TextureSource {
        val view = textures.createDynamic(bytes)
        dynamicTextures.stage(identifier, ResolvedTexture(view, textureSampler)) {
            val texture = view.texture()
            view.close()
            texture.close()
        }
        return IdentifierTextureSource(identifier, this)
    }
}
