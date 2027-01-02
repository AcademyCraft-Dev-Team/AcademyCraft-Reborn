package org.academy.api.client.gui.frame

import net.minecraft.resources.ResourceLocation
import org.academy.api.client.gui.text.atlas.GlyphSignal
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class FramePublicationTest {
    @Test
    fun `frame start publications run before every root callback and only once`() {
        UiFrame.clear()
        val log = mutableListOf<String>()
        UiFrame.postAtFrameStart {
            log += "publish"
            UiFrame.postAtFrameStart { log += "next" }
        }
        UiFrame.post { log += "callback" }

        UiFrame.onFrame()
        assertEquals(listOf("publish", "callback"), log)
        UiFrame.onFrame()
        assertEquals(listOf("publish", "callback", "next", "callback"), log)
        UiFrame.clear()
    }

    @Test
    fun `glyph readiness is published at frame start and remains frozen between roots`() {
        UiFrame.clear()
        GlyphSignal.clear()
        val font = ResourceLocation.fromNamespaceAndPath("academy", "test")
        GlyphSignal.markReady(font, 4)
        assertFalse(GlyphSignal.isReady(font, 4))
        UiFrame.onFrame()
        assertTrue(GlyphSignal.isReady(font, 4))

        GlyphSignal.markReady(font, 5)
        assertFalse(GlyphSignal.isReady(font, 5))
        assertTrue(GlyphSignal.isReady(font, 4))
        UiFrame.onFrame()
        assertTrue(GlyphSignal.isReady(font, 5))
        assertEquals(2L, GlyphSignal.version)
        UiFrame.clear()
        GlyphSignal.clear()
    }

    @Test
    fun `frame callbacks observe the frame used by extraction`() {
        UiFrame.clear()
        val log = mutableListOf<String>()
        UiFrame.post { log += "hud:${UiFrame.currentFrameId}" }

        UiFrame.onGameFrame()
        log += "screen:${UiFrame.currentFrameId}"

        assertEquals(listOf("hud:1", "screen:1"), log)
        UiFrame.clear()
    }
}
