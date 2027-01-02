package org.academy.api.client.gui.render

import com.mojang.blaze3d.GpuFormat
import com.mojang.blaze3d.textures.*
import java.util.OptionalDouble

internal class GpuTestTexture(
    usage: Int = GpuTexture.USAGE_TEXTURE_BINDING,
    format: GpuFormat = GpuFormat.RGBA8_UNORM,
    width: Int = 1,
    height: Int = 1,
    layers: Int = 1,
    levels: Int = 1,
    private val release: () -> Unit = { error("Borrowed texture closed") }
) : GpuTexture(usage, "test", format, width, height, layers, levels) {
    private var closed = false

    override fun isClosed() = closed

    override fun close() {
        closed = true
        release()
    }
}

internal open class GpuTestView(
    texture: GpuTexture = GpuTestTexture(),
    base: Int = 0,
    levels: Int = 1,
    private val release: () -> Unit = { error("Borrowed view closed") }
) : GpuTextureView(texture, base, levels) {
    private var closed = false

    override fun isClosed() = closed

    override fun close() {
        closed = true
        release()
    }
}

internal class GpuTestSampler(
    private val release: () -> Unit = { error("Borrowed sampler closed") }
) : GpuSampler() {
    override fun getAddressModeU() = AddressMode.CLAMP_TO_EDGE
    override fun getAddressModeV() = AddressMode.CLAMP_TO_EDGE
    override fun getMinFilter() = FilterMode.NEAREST
    override fun getMagFilter() = FilterMode.NEAREST
    override fun getMaxAnisotropy() = 1
    override fun getMaxLod(): OptionalDouble = OptionalDouble.empty()
    override fun close() = release()
}

internal inline fun <reified T> fakeBinding(): T = when (T::class) {
    GpuTextureView::class -> GpuTestView()
    GpuSampler::class -> GpuTestSampler()
    else -> error("Unsupported binding: ${T::class}")
} as T
