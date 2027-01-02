package org.academy.api.client.gui.text.atlas

import net.minecraft.resources.ResourceLocation
import java.util.concurrent.ConcurrentHashMap

object GlyphSignal {
    private val ready = ConcurrentHashMap.newKeySet<Key>()
    private val pendingReady = mutableSetOf<Key>()
    private var pending = false

    @Volatile
    var version = 0L
        private set

    @Synchronized
    fun bump() {
        pending = true
    }

    @Synchronized
    fun markReady(fontId: ResourceLocation, glyphIndex: Int) {
        pendingReady.add(Key(fontId, glyphIndex))
        pending = true
    }

    @Synchronized
    internal fun forget(fontId: ResourceLocation, glyphIndex: Int) {
        val key = Key(fontId, glyphIndex)
        ready.remove(key)
        pendingReady.remove(key)
        pending = true
    }

    fun isReady(fontId: ResourceLocation, glyphIndex: Int): Boolean =
        ready.contains(Key(fontId, glyphIndex))

    @Synchronized
    internal fun beginFrame() {
        if (!pending) return
        ready.addAll(pendingReady)
        pendingReady.clear()
        pending = false
        version++
    }

    @Synchronized
    internal fun clear() {
        ready.clear()
        pendingReady.clear()
        pending = false
        version = 0L
    }

    private data class Key(val fontId: ResourceLocation, val glyphIndex: Int)
}
