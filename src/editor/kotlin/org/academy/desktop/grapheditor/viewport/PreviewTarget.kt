package org.academy.desktop.grapheditor.viewport

import com.google.common.io.Closer
import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.GpuFormat
import java.io.Closeable

class PreviewTarget(name: String, depth: Boolean) :
    RenderTarget(name, depth, GpuFormat.RGBA8_UNORM) {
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
