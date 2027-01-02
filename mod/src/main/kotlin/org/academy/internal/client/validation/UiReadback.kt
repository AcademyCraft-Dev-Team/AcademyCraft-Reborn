package org.academy.internal.client.validation

import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.buffers.GpuBuffer
import net.minecraft.client.Minecraft

internal fun createUiSnapshot(): TextureTarget {
    val main = Minecraft.getInstance().gameRenderer.mainRenderTarget()
    return TextureTarget("UI smoke snapshot", main.width, main.height, GpuFormat.RGBA8_UNORM, null)
}

internal fun RenderTarget.readMainSnapshot(width: Int, height: Int, consume: (NativeImage) -> Unit) {
    val main = Minecraft.getInstance().gameRenderer.mainRenderTarget()
    check(main.height == this.height && main.width >= width)
    RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(
        checkNotNull(main.colorTexture), checkNotNull(colorTexture), 0, 0, 0, 0, 0, width, this.height
    )
    readUiPixels(this, width, height, consume)
}

internal fun readUiPixels(width: Int, height: Int, consume: (NativeImage) -> Unit) =
    readUiPixels(Minecraft.getInstance().gameRenderer.mainRenderTarget(), width, height, consume)

internal fun readUiPixels(target: RenderTarget, width: Int, height: Int, consume: (NativeImage) -> Unit) {
    require(width in 1..target.width && height in 1..target.height)
    val color = checkNotNull(target.colorTexture)
    val device = RenderSystem.getDevice()
    val encoder = device.createCommandEncoder()
    val buffer = device.createBuffer(
        { "UI smoke" }, GpuBuffer.USAGE_COPY_DST or GpuBuffer.USAGE_MAP_READ, 4L * width * height
    )
    try {
        encoder.copyTextureToBuffer(color, buffer, 0, 0, 0, target.height - height, width, height)
        RenderSystem.queueFencedTask {
            buffer.use {
                NativeImage(width, height, false).use { image ->
                    buffer.map(true, false).use { mapped ->
                        val data = mapped.data()
                        for (y in 0 until height) for (x in 0 until width) {
                            image.setPixelABGR(x, y, data.getInt(4 * ((height - 1 - y) * width + x)))
                        }
                    }
                    consume(image)
                }
            }
        }
    } catch (failure: Throwable) {
        if (!buffer.isClosed) buffer.close()
        throw failure
    }
}
