package org.academy.api.client.gui.text.shape

import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.text.model.TextBlob
import org.academy.api.client.gui.text.model.TextShapingOptions
import java.util.*

object ShapingCache {
    @Volatile
    var generation = 0L
        private set

    private data class Key(val text: String, val size: Float, val options: TextShapingOptions)
    private data class WrapKey(val content: Key, val width: Float, val locale: Locale)

    private class Lru<K, V>(private val limit: Int) : LinkedHashMap<K, V>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>): Boolean = size > limit
    }

    private val cache = Lru<Key, TextBlob>(512)
    private val wraps = Lru<WrapKey, String>(128)

    fun blob(text: CharSequence, size: Float, options: TextShapingOptions = TextShapingOptions.DEFAULT): TextBlob {
        UiSampleWindow.count("shapeRequests", 1)
        val key = Key(text.toString(), size, options)
        return cached(cache, key, "shapeHits") {
            UiSampleWindow.timed(UiSampleWindow.Detail.SHAPE) { TextShaper.shape(key.text, size, options) }
        }
    }

    internal fun wrapped(text: String, size: Float, width: Float, options: TextShapingOptions): String {
        val locale = Locale.getDefault()
        if (text.length > 4096) return TextShaper.wrapParagraphs(text, size, width, options, locale)
        val key = WrapKey(Key(text, size, options), width, locale)
        return cached(wraps, key, "textWrapHits") {
            TextShaper.wrapParagraphs(text, size, width, options, locale)
        }
    }

    private inline fun <K, V : Any> cached(entries: Lru<K, V>, key: K, hits: String, compute: () -> V): V {
        val version = generation
        synchronized(cache) { entries[key] }?.let {
            UiSampleWindow.count(hits, 1)
            return it
        }
        val value = compute()
        return synchronized(cache) {
            if (generation != version) value else entries.getOrPut(key) { value }
        }
    }

    fun clear() {
        synchronized(cache) {
            cache.clear()
            wraps.clear()
            generation++
        }
    }

    fun size(): Int = synchronized(cache) { cache.size }
}
