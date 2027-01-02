package org.academy.api.client.gui.text

import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.frame.FrameReplay
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.text.atlas.GlyphSignal
import org.academy.api.client.gui.text.device.GlyphExpander
import org.academy.api.client.gui.text.font.AwtFaceCache
import org.academy.api.client.gui.text.font.FontRepository
import org.academy.api.client.gui.text.glyph.bitmap.BitmapFacePool
import org.academy.api.client.gui.text.glyph.bitmap.GlyphRasterizer
import org.academy.api.client.gui.text.glyph.msdf.MsdfAtlas
import org.academy.api.client.gui.text.shape.ShapingCache
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class FontGenerationTest {
    private val id = FontRepository.DEFAULT_FONT_ID

    @Test
    fun `partially prepared and malformed replacements never replace the published face source`() = FrameReplay().use {
        val original = FontRepository.getFont(id)
        val bytes = FontRepository.bytes(id)
        val generation = ShapingCache.generation
        val other = id.withPath("fonts/wqy-microhei-modified.ttf")
        val replacement = FontRepository.bytes(other)
        val name = checkNotNull(AwtFaceCache.font(id, 12f)).fontName
        PreparedFonts().use { prepared ->
            assertThrows<IllegalStateException> {
                prepared.read(setOf(id, other)) { if (it == id) replacement else byteArrayOf(1, 2) }
            }
            assertSame(bytes, FontRepository.bytes(id))
        }
        assertThrows<IllegalStateException> { FontRepository.prepare(id, byteArrayOf(1, 2)) }
        assertSame(original, FontRepository.getFont(id))
        assertEquals(generation, ShapingCache.generation)
        BitmapFacePool.clear()
        assertEquals(original.face.num_glyphs(), BitmapFacePool.face(original).num_glyphs())

        val env = UiEnvironment.get()
        val oldFace = FontRepository.newFace(id)
        val oldCount = oldFace.num_glyphs()
        try {
            UiEnvironment.set(object : UiEnvironment by env {
                override fun openResource(namespace: String, path: String) = replacement.inputStream()
            })
            val current = FontRepository.loadFont(id)
            assertTrue(ShapingCache.generation > generation)
            assertArrayEquals(replacement, FontRepository.bytes(id))
            assertNotEquals(name, checkNotNull(AwtFaceCache.font(id, 12f)).fontName)
            assertNotEquals(oldCount, BitmapFacePool.face(current).num_glyphs())
            assertEquals(oldCount, oldFace.num_glyphs())
            assertEquals(1, FontRepository.faceCount(bytes))
        } finally {
            FontRepository.closeFace(oldFace)
            UiEnvironment.set(env)
            FontRepository.loadFont(id)
        }
        assertEquals(0, FontRepository.faceCount(bytes))
    }

    @Test
    fun `two roots cross 32 and 33 pixels together with one cold request and no late publication`() =
        FrameReplay().use {
            GlyphSignal.clear()
            val tasks = mutableListOf<Runnable>()
            val atlas = MsdfAtlas(id, 256, 48, 4f) { tasks.add(it) }
            fun bitmap(scale: Float, reveal: Int = 2) = GlyphExpander.decideBitmap(
                intArrayOf(4, 5), intArrayOf(0, 1), GlyphRasterizer.quantize(8f * scale), reveal,
                { glyph -> GlyphSignal.isReady(id, glyph) }
            ) { glyph, _ -> atlas.getOrGenerate(glyph, 65) }
            try {
                GlyphSignal.markReady(id, 4)
                UiFrame.onFrame()
                assertTrue(bitmap(4f))
                assertFalse(bitmap(4.125f, 1))
                assertTrue(tasks.isEmpty())
                UiFrame.onFrame()
                assertTrue(bitmap(4.125f))
                GlyphSignal.markReady(id, 5)
                assertTrue(bitmap(4.125f))
                assertEquals(1, tasks.size)
                UiFrame.onFrame()
                repeat(2) { assertFalse(bitmap(4.125f)) }
                UiFrame.onFrame()
                repeat(2) { assertTrue(bitmap(4f)) }
                atlas.close()
                GlyphSignal.clear()
                tasks.single().run()
                UiFrame.onFrame()
                assertEquals(0L, GlyphSignal.version)
                assertFalse(GlyphSignal.isReady(id, 5))
                assertEquals(0, atlas.pageCount())
            } finally {
                atlas.close()
                GlyphSignal.clear()
            }
        }
}
