package org.academy.api.client.gui.text

import org.academy.api.common.util.ScopedBinding
import org.academy.api.client.gui.frame.FrameReplay
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.text.font.FontRepository
import org.academy.api.client.gui.text.glyph.GlyphCacheKey
import org.academy.api.client.gui.text.glyph.bitmap.EmptyStrikeCache
import org.academy.api.client.gui.text.glyph.bitmap.GlyphRasterizer
import org.academy.api.client.gui.text.glyph.bitmap.GlyphStrikeCache
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class EmptyStrikeCacheTest {
    private val key = GlyphCacheKey(1, 3, 12f, 0, 0)

    @Test
    fun `failures and ink are retried and only successful empty rasters are retained`() {
        val cache = EmptyStrikeCache()
        val face = Any()
        val ink = GlyphRasterizer.RawGlyph(byteArrayOf(1), 1, 1, 0f, 0f, 1f)
        assertNull(cache.resolve(key, face) { null })
        assertSame(ink, cache.resolve(key, face) { ink })
        assertEquals(0, cache.size)
        assertNull(cache.resolve(key, face) { GlyphRasterizer.emptyRaster })
        assertNull(cache.resolve(key, face) { error("Repeated raster") })
        assertSame(ink, cache.resolve(key, Any()) { ink })
        for (other in listOf(
            key.copy(glyphIndex = 4),
            key.copy(rasterPx = 12.25f),
            key.copy(phaseX = 1),
            key.copy(phaseY = 1)
        )) {
            assertSame(ink, cache.resolve(other, face) { ink })
        }
    }

    @Test
    fun `oldest empty entries are evicted at the limit`() {
        val cache = EmptyStrikeCache(2)
        val face = Any()
        for (phase in 0..2) cache.resolve(key.copy(phaseX = phase), face) { GlyphRasterizer.emptyRaster }
        assertEquals(2, cache.size)
        assertNull(cache.resolve(key.copy(phaseX = 1), face) { error("Evicted wrong phase") })
        var retried = false
        cache.resolve(key, face) { retried = true; null }
        assertTrue(retried)
    }

    @Test
    fun `real space is cached only in the enabled scope and font republication clears it`() = FrameReplay().use {
        val id = FontRepository.DEFAULT_FONT_ID
        val face = FontRepository.getFont(id)
        val space = face.glyphIndex(' '.code)
        val cache = GlyphStrikeCache.emptyStrikes
        val recorder = UiSampleWindow.Recorder(null)
        try {
            assertNull(GlyphRasterizer.rasterRaw(face, space, 20f, 0, 0))
            ScopedBinding.where(UiSampleWindow.active, recorder).run {
                GlyphStrikeCache.withEmptyCache(true) {
                    repeat(2) { assertNull(GlyphStrikeCache.getGlyph(face, space, 20f, 0, 0)) }
                }
                assertNull(GlyphStrikeCache.getGlyph(face, space, 20f, 0, 0))
            }
            assertEquals(2L, recorder.counters["bitmapEmptyRasters"])
            assertEquals(1L, recorder.counters["bitmapEmptyHits"])
            assertEquals(1, cache.size)
            FontRepository.loadFont(id)
            assertEquals(0, cache.size)
            val current = FontRepository.getFont(id)
            assertNotSame(face, current)
            ScopedBinding.where(UiSampleWindow.active, recorder).run {
                GlyphStrikeCache.withEmptyCache(true) {
                    assertNull(GlyphStrikeCache.getGlyph(current, current.glyphIndex(' '.code), 20f, 0, 0))
                }
            }
            assertEquals(3L, recorder.counters["bitmapEmptyRasters"])
            assertEquals(1L, recorder.counters["bitmapEmptyHits"])
        } finally {
            cache.clear()
        }
    }

    @Test
    fun `nested bypass and failed expansion restore their caller's cache policy`() = FrameReplay().use {
        val face = FontRepository.getFont(FontRepository.DEFAULT_FONT_ID)
        val space = face.glyphIndex(' '.code)
        val recorder = UiSampleWindow.Recorder(null)
        fun request() = assertNull(GlyphStrikeCache.getGlyph(face, space, 20f, 0, 0))
        try {
            ScopedBinding.where(UiSampleWindow.active, recorder).run {
                assertThrows(IllegalStateException::class.java) {
                    GlyphStrikeCache.withEmptyCache(true) {
                        request()
                        GlyphStrikeCache.withEmptyCache(false) { request() }
                        request()
                        error("failed expansion")
                    }
                }
                request()
            }
            assertEquals(3L, recorder.counters["bitmapEmptyRasters"])
            assertEquals(1L, recorder.counters["bitmapEmptyHits"])
        } finally {
            GlyphStrikeCache.emptyStrikes.clear()
        }
    }

    @Test
    fun `full cache stays bounded and hits do not extend the oldest entry's lifetime`() {
        val cache = EmptyStrikeCache()
        val face = Any()
        val loaded = mutableListOf<Int>()
        fun request(index: Int) {
            val variant = key.copy(rasterPx = 8f + index / 16 * 0.25f, phaseX = index % 4, phaseY = index / 4 % 4)
            assertNull(cache.resolve(variant, face) {
                loaded.add(index)
                GlyphRasterizer.emptyRaster
            })
        }
        repeat(1024) {
            request(it)
            assertEquals(minOf(512, it + 1), cache.size)
        }
        assertEquals((0 until 1024).toList(), loaded)
        loaded.clear()
        listOf(512, 1023, 0, 512, 0).forEach(::request)
        assertEquals(listOf(0, 512), loaded)
        assertEquals(512, cache.size)
    }
}
