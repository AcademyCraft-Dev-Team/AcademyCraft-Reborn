package org.academy.api.client.gui.text.glyph

import org.academy.AcademyCraft
import org.academy.api.client.gui.text.font.FontRepository
import org.academy.api.client.gui.text.glyph.msdf.MsdfGlyphCache
import org.academy.api.client.gui.text.model.TextShapingOptions
import org.academy.api.client.gui.text.shape.ShapingCache
import java.util.concurrent.CancellationException

object GlyphPrewarm {
    private const val MAX_GLYPHS = 128
    private var scheduled = -1L

    @JvmOverloads
    fun onFontsReady(labels: List<String> = emptyList()) {
        val version = ShapingCache.generation
        if (!FontRepository.isFontsReady() || scheduled == version) return
        scheduled = version
        FontRepository.glyphExecutor.execute {
            fun valid() = version == ShapingCache.generation && !Thread.currentThread().isInterrupted
            if (!valid()) return@execute
            try {
                FontRepository.prepareLayout(::valid) {
                    for (label in labels) ShapingCache.blob(label, TextShapingOptions.DEFAULT_SIZE)
                }
                val codes = codePoints(labels)
                for (code in codes) {
                    synchronized(FontRepository) {
                        if (!valid() || !FontRepository.isFontsReady()) return@execute
                        val font = FontRepository.getFont(code)
                        val glyph = font.glyphIndex(code)
                        if (glyph != 0) MsdfGlyphCache.of(font).getGlyphByIndex(glyph, code)
                    }
                }
                AcademyCraft.getLogger()
                    .debug("Prepared {} terminal labels and requested {} glyphs", labels.size, codes.size)
            } catch (_: CancellationException) {
            } catch (failure: Exception) {
                AcademyCraft.getLogger().warn("Could not prepare terminal text", failure)
            }
        }
    }

    internal fun codePoints(labels: List<String>): Set<Int> {
        val codes = linkedSetOf<Int>()
        for (code in '!'.code..'~'.code) codes.add(code)
        for (label in labels) {
            var index = 0
            while (index < label.length && codes.size < MAX_GLYPHS) {
                val code = label.codePointAt(index)
                if (!Character.isISOControl(code) && !Character.isWhitespace(code) &&
                    Character.getType(code) != Character.FORMAT.toInt()
                ) codes.add(code)
                index += Character.charCount(code)
            }
        }
        return codes
    }
}
