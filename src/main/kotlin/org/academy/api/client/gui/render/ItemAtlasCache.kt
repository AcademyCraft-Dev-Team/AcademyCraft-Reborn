package org.academy.api.client.gui.render

import org.academy.api.client.gui.frame.UiSampleWindow

internal class ItemAtlasCache<T : AutoCloseable>(
    private val suggestedSize: (Int, Int) -> Int,
    private val create: (Int, Int) -> T,
    private val finish: (T) -> Unit,
    private val retire: (T) -> Unit
) : AutoCloseable {
    private var atlas: T? = null
    private var slot = 0
    private var size = 0
    private var generation = -1L
    private var inFrame = false

    fun prepare(slotSize: Int, resourceGeneration: Long, count: Int, tryPrepare: (T) -> Boolean): T {
        val current = atlas
        val compatible = slot == slotSize && generation == resourceGeneration
        if (current != null && compatible) {
            inFrame = true
            if (tryPrepare(current)) return current
            val side = size / slot
            if (count <= side.toLong() * side && tryPrepare(current)) return current
        }
        val required = suggestedSize(slotSize, count)
        if (current != null && compatible && required <= size) return current
        endFrame()
        val replacement = create(required, slotSize)
        atlas = replacement
        inFrame = true
        slot = slotSize
        size = required
        generation = resourceGeneration
        if (current != null) retire(current)
        UiSampleWindow.count("itemAtlasAllocations", 1)
        return replacement
    }

    fun endFrame() {
        if (inFrame) finishPage(checkNotNull(atlas))
    }

    private fun finishPage(page: T) {
        inFrame = false
        finish(page)
    }

    override fun close() {
        val current = atlas ?: return
        atlas = null
        AutoCloseable { retire(current) }.use {
            if (inFrame) finishPage(current)
        }
    }
}
