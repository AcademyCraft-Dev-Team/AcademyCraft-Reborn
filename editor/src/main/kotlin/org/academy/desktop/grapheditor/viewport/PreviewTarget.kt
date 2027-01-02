package org.academy.desktop.grapheditor.viewport

import com.mojang.blaze3d.pipeline.RenderTarget

internal class PreviewTarget(private val name: String, depth: Boolean) : RenderTarget(depth) {
    override fun createBuffers(width: Int, height: Int, checkError: Boolean) {
        try {
            super.createBuffers(width, height, checkError)
        } catch (failure: Throwable) {
            runCatching { destroyBuffers() }.onFailure(failure::addSuppressed)
            throw failure
        }
    }

    override fun destroyBuffers() {
        try {
            super.destroyBuffers()
        } finally {
            width = 0
            height = 0
        }
    }

    override fun toString(): String = name
}
