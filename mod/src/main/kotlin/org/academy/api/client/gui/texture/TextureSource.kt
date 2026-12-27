package org.academy.api.client.gui.texture

import org.academy.api.client.render.gpu.GpuSampler
import org.academy.api.client.render.gpu.GpuTextureView

interface TextureSource : AutoCloseable {
    fun getTextureView(): GpuTextureView?

    fun getPreferredSampler(): GpuSampler? = null

    override fun close() {
    }
}
