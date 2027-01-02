package org.academy.desktop.platform

import com.google.common.io.Closer
import com.mojang.blaze3d.platform.NativeImage
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.FastColor
import org.lwjgl.system.MemoryUtil
import org.academy.api.client.render.gpu.GpuFormat
import org.academy.api.client.render.gpu.GpuTexture
import org.academy.api.client.render.gpu.GpuTextureView
import org.academy.api.client.render.gpu.Graphics
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.InputStream

internal class DesktopTextures : Closeable {
    private val textures = mutableMapOf<ResourceLocation, GpuTextureView>()
    private val owned = Closer.create()
    private val missing by lazy { own(solid(0xff000000.toInt())) }
    private var closed = false

    fun createDynamic(bytes: ByteArray): GpuTextureView {
        check(!closed)
        return NativeImage.read(ByteArrayInputStream(bytes)).use(::upload)
    }

    @Synchronized
    fun load(identifier: ResourceLocation, open: () -> InputStream?): GpuTextureView {
        check(!closed)
        return textures.getOrPut(identifier) {
            val input = open() ?: return missing
            val view = try {
                input.use { NativeImage.read(it) }.use(::upload)
            } catch (_: Exception) {
                solid(0xffff00ff.toInt())
            }
            own(view)
        }
    }

    private fun own(view: GpuTextureView): GpuTextureView {
        owned.register(Closeable(view.texture()::close))
        owned.register(Closeable(view::close))
        return view
    }

    private fun solid(argb: Int): GpuTextureView = NativeImage(1, 1, false).use {
        it.setPixelRGBA(0, 0, FastColor.ABGR32.fromArgb32(argb))
        upload(it)
    }

    private fun upload(image: NativeImage): GpuTextureView {
        val device = Graphics.getDevice()
        val texture = device.createTexture(
            "ac_tex",
            GpuTexture.USAGE_COPY_DST or GpuTexture.USAGE_COPY_SRC or GpuTexture.USAGE_TEXTURE_BINDING,
            GpuFormat.RGBA8_UNORM,
            image.width, image.height, 1, 1
        )
        try {
            val bytes = MemoryUtil.memAlloc(image.width * image.height * Int.SIZE_BYTES)
            try {
                for (pixel in image.pixelsRGBA) bytes.putInt(pixel)
                bytes.flip()
                device.createCommandEncoder().writeToTexture(texture, bytes, 0, 0, 0, 0, image.width, image.height)
            } finally {
                MemoryUtil.memFree(bytes)
            }
            return device.createTextureView(texture)
        } catch (failure: Throwable) {
            runCatching { texture.close() }.onFailure(failure::addSuppressed)
            throw failure
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        textures.clear()
        owned.close()
    }
}
