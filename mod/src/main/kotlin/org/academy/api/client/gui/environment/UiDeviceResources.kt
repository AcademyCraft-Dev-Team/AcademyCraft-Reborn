package org.academy.api.client.gui.environment

import com.google.common.io.Closer
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.text.atlas.AtlasManager
import org.academy.api.client.gui.text.font.FontRepository
import org.academy.api.client.gui.text.glyph.bitmap.BitmapFacePool
import org.academy.api.client.thread.RenderThread
import java.io.Closeable

class UiDeviceResources(environment: UiEnvironment) : AutoCloseable {
    private val binding = UiEnvironment.bind(environment)
    private var closed = false

    @RenderThread
    override fun close() {
        if (closed) return
        closed = true
        binding.use {
            Closer.create().use { resources ->
                resources.register(Closeable { FontRepository.close() })
                resources.register(Closeable { BitmapFacePool.clear() })
                resources.register(Closeable { AtlasManager.closeAll() })
                resources.register(Closeable { UiContext.shutdown() })
            }
        }
    }
}
