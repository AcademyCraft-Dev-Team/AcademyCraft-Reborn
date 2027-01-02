package org.academy.api.client.gui.text.font

import org.lwjgl.system.MemoryUtil
import java.nio.ByteBuffer

internal class FontBytes(val data: ByteArray) {
    private val buffer = MemoryUtil.memAlloc(data.size).put(data).flip()
    private var references = 0

    fun retain(): ByteBuffer {
        references++
        return buffer
    }

    fun release() {
        check(references > 0)
        if (--references == 0) MemoryUtil.memFree(buffer)
    }
}
