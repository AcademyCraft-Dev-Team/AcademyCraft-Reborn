package org.academy.api.client.gui.environment

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.textures.FilterMode
import com.mojang.renderpearl.api.textures.GpuTexture
import com.mojang.renderpearl.api.textures.GpuTextureView
import com.mojang.renderpearl.api.textures.GpuSampler
import net.minecraft.client.renderer.texture.ExternalTextureProvider
import net.minecraft.client.renderer.texture.TextureHandle
import org.academy.api.client.gui.UiFailures

class UiImageTexture private constructor(val pixels: NativeImage) : TextureHandle, AutoCloseable {
    private var texture: GpuTexture? = null
    private var textureView: GpuTextureView? = null
    private lateinit var sampler: GpuSampler

    override fun textureView(): GpuTextureView = checkNotNull(textureView)

    override fun sampler(): GpuSampler = sampler

    fun provider() = ExternalTextureProvider(this) { _, _ -> }

    private var closed = false

    private fun initialize(label: String) {
        val device = RenderSystem.getDevice()
        texture = device.createTexture(
            label, GpuTexture.USAGE_COPY_DST or GpuTexture.USAGE_TEXTURE_BINDING,
            GpuFormat.RGBA8_UNORM, pixels.width, pixels.height, 1, 1
        )
        sampler = RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST)
        textureView = device.createTextureView(checkNotNull(texture))
        upload()
    }

    fun upload() {
        pixels.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), checkNotNull(texture))
    }

    override fun close() {
        if (closed) return
        closed = true
        val failures = UiFailures()
        textureView?.let { failures.attempt(it::close) }
        texture?.let { failures.attempt(it::close) }
        textureView = null
        texture = null
        failures.attempt(pixels::close)
        failures.throwIfAny()
    }

    companion object {
        @JvmStatic
        fun create(label: String, pixels: NativeImage): UiImageTexture {
            val owner = try {
                UiImageTexture(pixels)
            } catch (failure: Throwable) {
                pixels.close()
                throw failure
            }
            try {
                owner.initialize(label)
                return owner
            } catch (failure: Throwable) {
                runCatching { owner.close() }.exceptionOrNull()?.let(failure::addSuppressed)
                throw failure
            }
        }
    }
}
