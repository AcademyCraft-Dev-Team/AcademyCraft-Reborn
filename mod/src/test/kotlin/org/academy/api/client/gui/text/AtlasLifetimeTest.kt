package org.academy.api.client.gui.text

import net.minecraft.resources.ResourceLocation
import org.academy.api.client.gui.text.atlas.AtlasManager
import org.academy.api.client.gui.text.atlas.GlyphSignal
import org.academy.api.client.gui.text.glyph.bitmap.BitmapAtlas
import org.academy.api.client.gui.text.glyph.msdf.MsdfAtlas
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class AtlasLifetimeTest {
    @Test
    fun queueLimitRejectionRetryAndGenerationCancellation() {
        val tasks = mutableListOf<Runnable>()
        val id = ResourceLocation.parse("academy:backlog")
        var reject = true
        val atlas = MsdfAtlas(id, 256, 48, 4f) { task ->
            if (reject) throw java.util.concurrent.RejectedExecutionException()
            tasks.add(task)
        }
        try {
            assertNull(atlas.getOrGenerate(1, 65))
            reject = false
            atlas.getOrGenerate(1, 65)
            assertEquals(1, tasks.size)
            repeat(10000) { atlas.getOrGenerate(it, 0x4e00 + it) }
            assertEquals(1, tasks.size)
            val statuses = MsdfAtlas::class.java.getDeclaredField("glyphStatuses").apply { isAccessible = true }
            assertEquals(1024, (statuses.get(atlas) as Map<*, *>).size)
            atlas.close()
            tasks.single().run()
            assertTrue((statuses.get(atlas) as Map<*, *>).isEmpty())
            assertEquals(0, atlas.pageCount())
        } finally {
            atlas.close()
            GlyphSignal.clear()
        }
    }

    @Test
    fun protectsLivePagesAndEvictsOldestAtFrameBoundary() {
        val visits = listOf(9L, 3L, 6L, 10L)
        assertEquals(setOf(3L), AtlasManager.coldPages(visits, 3, 10) { it })
        assertEquals(setOf(3L, 6L), AtlasManager.coldPages(visits, 1, 10) { it })
        assertEquals(setOf(3L, 6L, 9L), AtlasManager.coldPages(visits, 1, 12) { it })
        val atlas = BitmapAtlas.create()
        assertNull(atlas.reserve(Int.MAX_VALUE, 10))
        assertEquals(0, atlas.pageCount())
    }

    @Test
    fun forgetDropsPendingAndVisibleReadiness() {
        val id = ResourceLocation.parse("academy:lifetime")
        GlyphSignal.markReady(id, 1)
        GlyphSignal.beginFrame()
        GlyphSignal.markReady(id, 2)
        GlyphSignal.forget(id, 1)
        GlyphSignal.forget(id, 2)
        GlyphSignal.beginFrame()
        assertFalse(GlyphSignal.isReady(id, 1))
        assertFalse(GlyphSignal.isReady(id, 2))
        GlyphSignal.clear()
    }
}
