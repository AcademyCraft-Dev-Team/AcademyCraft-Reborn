package org.academy.api.client.gui.text.atlas

import org.academy.AcademyCraft
import net.minecraft.server.packs.resources.ResourceManager
import net.minecraft.resources.ResourceLocation
import net.minecraft.client.renderer.texture.AbstractTexture
import net.minecraft.client.gui.font.GlyphRenderTypes
import net.minecraft.client.Minecraft
import org.academy.api.client.render.gpu.Graphics
import com.mojang.blaze3d.systems.RenderSystem
import org.academy.api.client.render.gpu.GpuFormat
import org.academy.api.client.render.gpu.GpuTexture
import org.academy.api.client.render.gpu.GpuTextureView
import java.nio.ByteBuffer

class AtlasPage(
    val size: Int,
    val format: GpuFormat,
    label: String
) {
    val texture: GpuTexture = Graphics.getDevice().createTexture(
        label,
        GpuTexture.USAGE_COPY_DST or GpuTexture.USAGE_COPY_SRC or GpuTexture.USAGE_TEXTURE_BINDING,
        format,
        size, size, 1, 1
    )

    val textureView: GpuTextureView = Graphics.getDevice().createTextureView(texture)

    private val allocator = SkylineAllocator(size, size)
    private var registeredName: ResourceLocation? = null
    private var glyphTypes: GlyphRenderTypes? = null

    constructor(size: Int, label: String) : this(size, GpuFormat.RGBA8_UNORM, label)

    fun reserve(width: Int, height: Int): AtlasRect? = allocator.allocate(width, height)

    fun upload(rect: AtlasRect, buffer: ByteBuffer) {
        RenderSystem.assertOnRenderThread()
        val encoder = Graphics.getDevice().createCommandEncoder()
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
        registeredName?.let { Minecraft.getInstance().textureManager.release(it) }
        registeredName = null
        glyphTypes = null
        textureView.close()
        texture.close()
    }
}
