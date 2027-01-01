package org.academy.desktop.grapheditor.viewport

import com.google.common.io.Closer
import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import java.io.Closeable

internal class PreviewTarget(name: String, depth: Boolean) :
    RenderTarget(name, GpuFormat.RGBA8_UNORM, if (depth) GpuFormat.D32_FLOAT else null) {
    override fun createBuffers(width: Int, height: Int) {
        try {
            super.createBuffers(width, height)
        } catch (failure: Throwable) {
            runCatching { destroyBuffers() }.onFailure(failure::addSuppressed)
            throw failure
        }
    }

    override fun destroyBuffers() {
        RenderSystem.assertOnRenderThread()
        Closer.create().use { resources ->
            colorTextureView?.let { resources.register(Closeable(it::close)) }
            colorTexture?.let { resources.register(Closeable(it::close)) }
            depthTextureView?.let { resources.register(Closeable(it::close)) }
            depthTexture?.let { resources.register(Closeable(it::close)) }
            depthTexture = null
            depthTextureView = null
            colorTexture = null
            colorTextureView = null
            width = 0
            height = 0
        }
    }
}
