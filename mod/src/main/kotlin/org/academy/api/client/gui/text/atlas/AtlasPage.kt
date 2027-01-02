package org.academy.api.client.gui.text.atlas

import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.font.GlyphRenderTypes
import net.minecraft.client.renderer.texture.AbstractTexture
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.packs.resources.ResourceManager
import org.academy.AcademyCraft
import org.academy.api.client.gui.UiFailures
import org.academy.api.client.render.gpu.GpuFormat
import org.academy.api.client.render.gpu.GpuTexture
import org.academy.api.client.render.gpu.GpuTextureView
import org.academy.api.client.render.gpu.Graphics
import java.nio.ByteBuffer

class AtlasPage(
    val size: Int,
    val format: GpuFormat,
    label: String
) {
    private val allocator = SkylineAllocator(size, size)
    internal var lastUse = org.academy.api.client.gui.frame.UiFrame.currentFrameId
        private set
    private var closed = false

    val texture: GpuTexture = Graphics.getDevice().createTexture(
        label,
        GpuTexture.USAGE_COPY_DST or GpuTexture.USAGE_COPY_SRC or GpuTexture.USAGE_TEXTURE_BINDING,
        format,
        size, size, 1, 1
    )

    val textureView: GpuTextureView = try {
        Graphics.getDevice().createTextureView(texture)
    } catch (failure: Throwable) {
        runCatching { texture.close() }.onFailure(failure::addSuppressed)
        throw failure
    }

    init {
        owners[textureView] = this
    }

    internal fun touch() {
        lastUse = org.academy.api.client.gui.frame.UiFrame.currentFrameId
    }

    companion object {
        private val owners = java.util.IdentityHashMap<GpuTextureView, AtlasPage>()

        internal fun touch(view: GpuTextureView) {
            owners[view]?.touch()
        }
    }
    private var registeredName: ResourceLocation? = null
    private var glyphTypes: GlyphRenderTypes? = null

    constructor(size: Int, label: String) : this(size, GpuFormat.RGBA8_UNORM, label)

    fun reserve(width: Int, height: Int): AtlasRect? = allocator.allocate(width, height)

    fun upload(rect: AtlasRect, buffer: ByteBuffer) {
        RenderSystem.assertOnRenderThread()
        val encoder = Graphics.getDevice().createCommandEncoder()
        touch()
        encoder.writeToTexture(texture, buffer, 0, 0, rect.x, rect.y, rect.width, rect.height)
    }

    internal fun renderTypes(): GlyphRenderTypes {
        glyphTypes?.let { return it }
        val name = AcademyCraft.academy("font/atlas_" + texture.id())
        Minecraft.getInstance().textureManager.register(name, object : AbstractTexture() {
            override fun load(manager: ResourceManager) {
                id = texture.id()
            }

            override fun releaseId() {
                id = -1
            }
        })
        registeredName = name
        return GlyphRenderTypes.createForIntensityTexture(name).also { glyphTypes = it }
    }

    fun close() {
        if (closed) return
        closed = true
        owners.remove(textureView)
        val failures = UiFailures()
        registeredName?.let { name -> failures.attempt { Minecraft.getInstance().textureManager.release(name) } }
        registeredName = null
        glyphTypes = null
        failures.attempt(textureView::close)
        failures.attempt(texture::close)
        failures.throwIfAny()
    }
}
