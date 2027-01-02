package org.academy.internal.client.app.tutorial

import org.academy.api.common.util.ScopedBinding
import org.academy.api.client.gui.frame.FrameReplay
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.render.layoutIfDirty
import org.academy.api.client.gui.text.font.FontRepository
import org.academy.api.client.gui.text.glyph.GlyphPrewarm
import org.academy.api.client.gui.text.shape.ShapingCache
import org.academy.api.client.gui.widget.WidgetContainer
import org.academy.api.client.resources.R
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.concurrent.CancellationException
import java.util.concurrent.Executor
import java.util.concurrent.Executors

class OpeningPreparationTest {
    @Test
    fun `only the first open consumes the detached measured page and its text`() = FrameReplay().use { replay ->
        val previous = FontRepository.searchOrder()
        try {
            FontRepository.getFont(FontRepository.DEFAULT_FONT_ID)
            FontRepository.setFontSearchOrder(emptyList())
            ShapingCache.clear()
            val callbacks = UiFrame.callbackCount
            val opening = TutorialOpening()
            Executors.newSingleThreadExecutor().use { opening.prepare(it) }
            val page = checkNotNull(opening.take()) as WidgetContainer
            assertNull(opening.take())
            assertFalse(page.isAttached())
            assertNull(page.parent)
            assertEquals(callbacks, UiFrame.callbackCount)
            assertEquals(R.ui.terminal_hud.unfolded_main_width, page.width)
            assertEquals(R.ui.terminal_hud.main_height, page.height)
            assertTrue(ShapingCache.size() > 0)
            replay.a.addChild("home", page)
            val recorder = UiSampleWindow.Recorder(null)
            ScopedBinding.where(UiSampleWindow.active, recorder).run { replay.a.layoutIfDirty(page.width, page.height) }
            assertTrue(page.isAttached())
            assertFalse("textWraps" in recorder.counters)
            assertFalse("shapeRequests" in recorder.counters)
            opening.prepare { fail<Unit>("Must not prepare another page after first use") }
        } finally {
            FontRepository.setFontSearchOrder(previous)
            ShapingCache.clear()
        }
    }

    @Test
    fun `queued work is coalesced and cannot publish after early use reload or shutdown`() {
        val tasks = ArrayDeque<Runnable>()
        val executor = Executor(tasks::addLast)
        val early = TutorialOpening()
        early.prepare(executor)
        early.prepare(executor)
        assertNull(early.take())
        tasks.removeFirst().run()
        assertTrue(tasks.isEmpty())
        assertNull(early.take())

        val reload = TutorialOpening()
        reload.prepare(executor)
        ShapingCache.clear()
        reload.prepare(executor)
        assertEquals(2, tasks.size)
        tasks.removeFirst().run()
        reload.discard()
        tasks.removeFirst().run()
        assertNull(reload.take())
    }

    @Test
    fun `cancelled preparation cannot load a missing font or publish new text`() {
        ShapingCache.clear()
        FontRepository.prepareLayout({ false }) {
            assertThrows<CancellationException> { ShapingCache.blob("cancel", 8f) }
            assertThrows<CancellationException> {
                FontRepository.getFont(FontRepository.DEFAULT_FONT_ID.withPath("missing.ttf"))
            }
        }
        assertEquals(0, ShapingCache.size())
    }

    @Test
    fun `glyph requests are unique bounded and preserve supplementary characters`() {
        val codes = GlyphPrewarm.codePoints(listOf("标题标题 A\n\u200D🚀", "标题"))
        assertEquals(97, codes.size)
        assertTrue(codes.containsAll(listOf('A'.code, '标'.code, '题'.code, 0x1F680)))
        val long = (0x4E00..0x4EFF).map { it.toChar() }.joinToString("")
        assertEquals(128, GlyphPrewarm.codePoints(listOf(long)).size)
    }
}
