package org.academy.api.client.gui.text.glyph.bitmap

import org.academy.api.common.util.ScopedBinding
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.text.atlas.AtlasManager
import org.academy.api.client.gui.text.font.FontFace
import org.academy.api.client.gui.text.glyph.GlyphCacheKey
import org.lwjgl.system.MemoryUtil
import java.util.concurrent.ConcurrentHashMap

internal class EmptyStrikeCache(private val limit: Int = 512) {
    private val entries = LinkedHashMap<GlyphCacheKey, Any>()

    val size get() = entries.size

    fun clear() = entries.clear()

    fun resolve(key: GlyphCacheKey, face: Any, load: () -> GlyphRasterizer.RawGlyph?): GlyphRasterizer.RawGlyph? {
        if (entries[key] === face) {
            UiSampleWindow.count("bitmapEmptyHits", 1)
            return null
        }
        val raw = load()
        if (raw !== GlyphRasterizer.emptyRaster) return raw
        entries[key] = face
        if (entries.size > limit) entries.remove(entries.keys.first())
        return null
    }
}

object GlyphStrikeCache {
    private val CACHE = ConcurrentHashMap<GlyphCacheKey, GlyphStrike>()
    private val cacheEmpty = ScopedBinding.newInstance<Boolean>()
    internal val emptyStrikes = EmptyStrikeCache()

    internal fun <T> withEmptyCache(enabled: Boolean, action: () -> T): T {
        if (!enabled && !cacheEmpty.isBound) return action()
        return ScopedBinding.where(cacheEmpty, enabled).call<T, RuntimeException> { action() }
    }

    fun clear() {
        CACHE.clear()
        emptyStrikes.clear()
    }

    internal fun evict(cold: Set<org.academy.api.client.gui.text.atlas.AtlasPage>) {
        CACHE.entries.removeIf { it.value.page in cold }
    }

    fun size(): Int = CACHE.size

    fun getGlyph(
        font: FontFace,
        glyphIndex: Int,
        rasterPx: Float,
        phaseX: Int,
        phaseY: Int
    ): GlyphStrike? {
        val quantized = GlyphRasterizer.quantize(rasterPx)
        if (quantized < 1f) return null
        UiSampleWindow.count("bitmapRequests", 1)
        val key = GlyphCacheKey(System.identityHashCode(font), glyphIndex, quantized, phaseX, phaseY)
        CACHE[key]?.let {
            it.page.touch()
            UiSampleWindow.count("bitmapHits", 1)
            return it
        }
        val raw = if (cacheEmpty.orElse(false)) {
            emptyStrikes.resolve(key, font) { rasterize(font, key) }
        } else rasterize(font, key)?.takeUnless { it === GlyphRasterizer.emptyRaster }
        val glyph = store(raw ?: return null, quantized) ?: return null
        CACHE[key] = glyph
        return glyph
    }

    private fun rasterize(font: FontFace, key: GlyphCacheKey) =
        UiSampleWindow.timed(UiSampleWindow.Detail.BITMAP_RASTER) {
            GlyphRasterizer.rasterForCache(font, key.glyphIndex, key.rasterPx, key.phaseX, key.phaseY)
        }

    private fun store(raw: GlyphRasterizer.RawGlyph, quantizedRasterPx: Float): GlyphStrike? {
        val width = raw.width
        val height = raw.height
        val atlas = AtlasManager.bitmap()
        val reservation = atlas.reserve(width, height) ?: return null

        val inkRect = reservation.inkRect
        UiSampleWindow.timed(UiSampleWindow.Detail.BITMAP_UPLOAD) { upload(atlas, reservation, raw.pixels) }
        UiSampleWindow.count("bitmapUploads", 1)
        UiSampleWindow.count("bitmapUploadBytes", reservation.rect.width * reservation.rect.height)
        val texSize = reservation.page.size
        return GlyphStrike(
            reservation.page,
            inkRect.x.toFloat() / texSize,
            inkRect.y.toFloat() / texSize,
            (inkRect.x + width).toFloat() / texSize,
            (inkRect.y + height).toFloat() / texSize,
            raw.bearingLeft, raw.bearingTop, raw.advance,
            width, height,
            quantizedRasterPx
        )
    }

    private fun upload(atlas: BitmapAtlas, reservation: BitmapAtlas.Reservation, pixels: ByteArray) {
        val buffer = MemoryUtil.memAlloc(pixels.size)
        try {
            buffer.put(pixels)
            buffer.flip()
            atlas.upload(reservation, buffer)
        } finally {
            MemoryUtil.memFree(buffer)
        }
    }
}
