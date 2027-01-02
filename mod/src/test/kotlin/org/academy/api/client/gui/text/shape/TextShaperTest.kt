package org.academy.api.client.gui.text.shape

import org.academy.api.common.util.ScopedBinding
import org.academy.api.client.gui.frame.FrameReplay
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.text.font.AwtFaceCache
import org.academy.api.client.gui.text.font.FontRepository
import org.academy.api.client.gui.text.model.FontStyle
import org.academy.api.client.gui.text.model.TextShapingOptions
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.awt.Font
import java.awt.font.LineBreakMeasurer
import java.awt.font.TextAttribute
import java.text.AttributedString

class TextShaperTest {
    private val id = FontRepository.DEFAULT_FONT_ID
    private val cjk = id.withPath("fonts/wqy-microhei-modified.ttf")

    @Test
    fun `staged AWT bases read the pending bytes without changing the active font`() = FrameReplay().use {
        val active = checkNotNull(AwtFaceCache.font(id, 9f))
        val pending = AwtFaceCache.Faces()
        pending.prepare(id, FontRepository.bytes(cjk))
        val replacement = checkNotNull(pending.font(id, 9f, Font.PLAIN))
        assertNotEquals(active.fontName, replacement.fontName)
        assertSame(active, AwtFaceCache.font(id, 9f))
        assertSame(replacement, pending.font(id, 9f, Font.PLAIN))
    }

    @Test
    fun `each explicit line retains its UTF16 offsets and font runs reset the pen at newlines`() = FrameReplay().use {
        val previous = FontRepository.searchOrder()
        try {
            FontRepository.getFont(id)
            FontRepository.getFont(cjk)
            FontRepository.setFontSearchOrder(listOf(cjk))
            val options = TextShapingOptions(letterSpacing = 0.125f, textScaleX = 1.25f, lineSpacingExtra = 2f)
            val blob = TextShaper.shape("A中B\n\nA中B\n", 8f, options)
            assertEquals(listOf(0 to 3, 4 to 4, 5 to 8, 9 to 9), blob.lines.map { it.charStart to it.charEnd })
            assertEquals(listOf(id, cjk, id, id, cjk, id), blob.runs.map { it.fontId })
            assertEquals(listOf(0, 1, 2, 5, 6, 7), blob.runs.map { it.charIndices.single() })
            var x = 0f
            for ((index, run) in blob.runs.take(3).withIndex()) {
                val font = checkNotNull(AwtFaceCache.font(run.fontId, 8f))
                val chars = charArrayOf(blob.text[index])
                val vector = font.layoutGlyphVector(AwtFaceCache.renderContext, chars, 0, 1, Font.LAYOUT_LEFT_TO_RIGHT)
                val advance = vector.getGlyphPosition(1).x.toFloat() * options.textScaleX + 1f
                assertEquals(vector.getGlyphCode(0), run.glyphIndices.single())
                assertEquals(x, run.positionsX.single())
                assertEquals(advance, run.advances.single())
                assertArrayEquals(run.positionsX, blob.runs[index + 3].positionsX)
                x += advance
            }
            assertEquals(x, blob.width)
            assertTrue(blob.lines.zipWithNext().all { (a, b) -> a.baselineY < b.baselineY })
        } finally {
            FontRepository.setFontSearchOrder(previous)
        }
    }

    @Test
    fun `offset only wrapping matches full layouts including whitespace and forced breaks`() = FrameReplay().use {
        val options = TextShapingOptions(preferredFont = id)
        val text = "Start   a longword   end \n\nnext line\n"
        val font = checkNotNull(AwtFaceCache.font(id, 9.5f))
        for (width in listOf(1f, 12.5f, 42f, 500f)) {
            val expected = text.split('\n').joinToString("\n") { paragraph ->
                if (paragraph.isEmpty()) return@joinToString ""
                val source = AttributedString(paragraph)
                source.addAttribute(TextAttribute.FONT, font)
                val lines = LineBreakMeasurer(source.iterator, AwtFaceCache.renderContext)
                buildList {
                    while (lines.position < paragraph.length) {
                        val start = lines.position
                        checkNotNull(lines.nextLayout(width))
                        add(paragraph.substring(start, lines.position))
                    }
                }.joinToString("\n")
            }
            assertEquals(expected, TextMeasurer.wrap(text, 9.5f, width, options))
        }
    }

    @Test
    fun `wrapping reuses only matching constraints and retires results on a font change`() = FrameReplay().use {
        val recorder = UiSampleWindow.Recorder(null)
        val text = "one two three"
        val options = TextShapingOptions(preferredFont = id)
        ShapingCache.clear()
        ScopedBinding.where(UiSampleWindow.active, recorder).run {
            val first = TextMeasurer.wrap(text, 8f, 24f, options)
            assertSame(first, TextMeasurer.wrap(text, 8f, 24f, options))
            assertNotEquals(first, TextMeasurer.wrap(text, 8f, 240f, options))
            TextMeasurer.wrap(text, 9f, 24f, options)
            TextMeasurer.wrap(text, 8f, 24f, options.copy(fontStyle = FontStyle.BOLD))
            TextMeasurer.wrap("other", 8f, 24f, options)
            ShapingCache.clear()
            assertEquals(first, TextMeasurer.wrap(text, 8f, 24f, options))
        }
        assertEquals(7L, recorder.counters["textWraps"])
        assertEquals(1L, recorder.counters["textWrapHits"])
    }
}
