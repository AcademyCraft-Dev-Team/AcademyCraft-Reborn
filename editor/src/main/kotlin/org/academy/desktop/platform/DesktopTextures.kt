package org.academy.desktop.platform

import org.academy.api.client.render.gpu.Graphics
import com.mojang.blaze3d.platform.NativeImage
import org.academy.api.client.render.gpu.GpuFormat
import org.academy.api.client.render.gpu.GpuTexture
import org.academy.api.client.render.gpu.GpuTextureView
import net.minecraft.resources.ResourceLocation
import org.lwjgl.system.MemoryUtil
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

object DesktopTextures {
    private val textures = ConcurrentHashMap<ResourceLocation, GpuTexture>()

    private val dynamicTextures = ConcurrentHashMap<ResourceLocation, GpuTexture>()

    private val missing: GpuTextureView by lazy {
        Graphics.getDevice().createTextureView(createSolid(0xFF000000.toInt()))
    }

    fun register(identifier: ResourceLocation, bytes: ByteArray) {
        val texture = NativeImage.read(ByteArrayInputStream(bytes)).use { upload(it) }
        dynamicTextures[identifier]?.close()
        dynamicTextures[identifier] = texture
    }

    fun load(identifier: ResourceLocation, input: InputStream?): GpuTextureView {
        dynamicTextures[identifier]?.let { return Graphics.getDevice().createTextureView(it) }
        if (input == null) return missing
        val texture = textures.computeIfAbsent(identifier) {
            try {
                input.use { stream -> NativeImage.read(stream) }.let { image ->
                    val uploaded = upload(image)
                    image.close()
                    uploaded
                }
            } catch (_: Exception) {
                createSolid(0xFFFF00FF.toInt())
            }
        }
        return Graphics.getDevice().createTextureView(texture)
    }

    private fun upload(image: NativeImage): GpuTexture {
        val device = Graphics.getDevice()
        val width = image.width
        val height = image.height
        val texture = device.createTexture(
            "ac_tex",
            GpuTexture.USAGE_COPY_DST or GpuTexture.USAGE_COPY_SRC or GpuTexture.USAGE_TEXTURE_BINDING,
            GpuFormat.RGBA8_UNORM,
            width, height, 1, 1
        )
        val bytes = MemoryUtil.memAlloc(width * height * 4)
        for (pixel in image.pixelsRGBA) {
            bytes.put((pixel and 0xFF).toByte())
            bytes.put(((pixel shr 8) and 0xFF).toByte())
            bytes.put(((pixel shr 16) and 0xFF).toByte())
            bytes.put(((pixel shr 24) and 0xFF).toByte())
        }
        bytes.flip()
        val encoder = device.createCommandEncoder()
        encoder.writeToTexture(texture, bytes, 0, 0, 0, 0, width, height)
        MemoryUtil.memFree(bytes)
        return texture
    }

    private fun createSolid(argb: Int): GpuTexture {
        val width = 1
        val height = 1
        val device = Graphics.getDevice()
        val texture = device.createTexture(
            "ac_missing",
            GpuTexture.USAGE_COPY_DST or GpuTexture.USAGE_COPY_SRC or GpuTexture.USAGE_TEXTURE_BINDING,
            GpuFormat.RGBA8_UNORM,
            width, height, 1, 1
        )
        val bytes = MemoryUtil.memAlloc(width * height * 4)
        repeat(width * height) {
            bytes.put(((argb shr 16) and 0xFF).toByte())
            bytes.put(((argb shr 8) and 0xFF).toByte())
            bytes.put((argb and 0xFF).toByte())
            bytes.put(((argb shr 24) and 0xFF).toByte())
        }
        bytes.flip()
        val encoder = device.createCommandEncoder()
        encoder.writeToTexture(texture, bytes, 0, 0, 0, 0, width, height)
        MemoryUtil.memFree(bytes)
        return texture
    }

    fun close() {
        textures.values.forEach { it.close() }
        dynamicTextures.values.forEach { it.close() }
        textures.clear()
        dynamicTextures.clear()
    }
}
