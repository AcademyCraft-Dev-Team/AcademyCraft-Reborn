package org.academy.api.client.gui.text.shape

import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.text.font.AwtFaceCache
import org.academy.api.client.gui.text.font.FontFace
import org.academy.api.client.gui.text.font.FontLineMetrics
import org.academy.api.client.gui.text.font.FontRepository
import org.academy.api.client.gui.text.model.*
import java.awt.Font
import java.awt.font.LineBreakMeasurer
import java.awt.font.LineMetrics
import java.awt.font.TextAttribute
import java.text.AttributedString
import java.text.Bidi
import java.text.BreakIterator
import java.util.*

object TextShaper {
    fun shape(text: String, fontSize: Float, options: TextShapingOptions = TextShapingOptions.DEFAULT): TextBlob {
        if (text.isEmpty()) return TextBlob(text, emptyList(), emptyList(), 0f, 0f)
        FontRepository.checkLayout()

        val lines = ArrayList<TextLine>()
        val runs = ArrayList<GlyphRun>()
        var top = 0f
        var maxRight = 0f
        var charBase = 0
        var lastLineBottom = 0f

        for (paragraph in text.split('\n')) {
            var lineTop = 0f
            var lineAscent = 0f
            var lineDescent = 0f
            var lineBottom = 0f
            var lineLeading = 0f
            var x = 0f
            if (paragraph.isEmpty()) {
                val flm = defaultFontLineMetrics(fontSize)
                lineTop = flm.top
                lineAscent = flm.ascent
                lineDescent = flm.descent
                lineBottom = flm.bottom
                lineLeading = flm.leading
            }
            forEachFontRun(paragraph, fontSize, options) { face, font, start, end ->
                val flm = face.lineMetrics(fontSize)
                lineTop = maxOf(lineTop, flm.top)
                lineAscent = maxOf(lineAscent, flm.ascent)
                lineDescent = maxOf(lineDescent, flm.descent)
                lineBottom = maxOf(lineBottom, flm.bottom)
                lineLeading = maxOf(lineLeading, flm.leading)

                val segment = paragraph.substring(start, end)
                if (font == null) {
                    x += fallbackAdvance(segment, fontSize)
                } else {
                    val chars = segment.toCharArray()
                    val rtl = Bidi.requiresBidi(chars, 0, chars.size) && !Bidi(segment, 0).baseIsLeftToRight()
                    val flags = if (rtl) Font.LAYOUT_RIGHT_TO_LEFT else Font.LAYOUT_LEFT_TO_RIGHT
                    val gv = font.layoutGlyphVector(AwtFaceCache.renderContext, chars, 0, chars.size, flags)
                    val n = gv.numGlyphs
                    val indices = gv.getGlyphCodes(0, n, null)
                    val charIndices = gv.getGlyphCharIndices(0, n, null)
                    val points = gv.getGlyphPositions(0, n + 1, null)
                    val positions = FloatArray(n)
                    val advances = FloatArray(n)
                    val spacing = options.letterSpacing * fontSize
                    for (g in 0 until n) {
                        val pos = points[g * 2] - points[0]
                        val next = points[g * 2 + 2] - points[0]
                        positions[g] = x + pos * options.textScaleX + spacing * g
                        advances[g] = (next - pos) * options.textScaleX + spacing
                        charIndices[g] += charBase + start
                    }
                    runs.add(GlyphRun(face.descriptor.identifier, indices, positions, advances, charIndices))
                    x += (points[n * 2] - points[0]) * options.textScaleX + spacing * n
                }
            }
            if (x > maxRight) maxRight = x
            val above = if (lines.isEmpty() && options.includeFontPadding) lineTop else lineAscent
            lines.add(TextLine(charBase, charBase + paragraph.length, top + above, above, lineDescent, lineLeading))
            lastLineBottom = lineBottom
            top += lineAdvance(above, lineDescent, options)
            charBase += paragraph.length + 1
        }

        if (options.includeFontPadding) {
            val last = lines.last()
            if (lastLineBottom > last.descent) {
                lines[lines.lastIndex] =
                    TextLine(last.charStart, last.charEnd, last.baselineY, last.ascent, lastLineBottom, last.leading)
                top += lastLineBottom - last.descent
            }
        }

        return TextBlob(text, runs, lines, maxRight, top)
    }

    fun wrap(
        text: String,
        fontSize: Float,
        maxWidth: Float,
        options: TextShapingOptions = TextShapingOptions.DEFAULT
    ): String {
        if (text.isEmpty() || maxWidth <= 0f || !maxWidth.isFinite()) return text
        FontRepository.checkLayout()
        UiSampleWindow.count("textWraps", 1)
        return UiSampleWindow.timed(UiSampleWindow.Detail.WRAP) {
            ShapingCache.wrapped(
                text,
                fontSize,
                maxWidth,
                options
            )
        }
    }

    internal fun wrapParagraphs(
        text: String, fontSize: Float, maxWidth: Float, options: TextShapingOptions, locale: Locale
    ): String {
        val out = StringBuilder(text.length + 8)
        var firstParagraph = true
        for (paragraph in text.split('\n')) {
            if (!firstParagraph) out.append('\n')
            firstParagraph = false
            if (paragraph.isEmpty()) continue

            val attributed = AttributedString(paragraph)
            forEachFontRun(paragraph, fontSize, options) { _, font, start, end ->
                if (font != null) attributed.addAttribute(TextAttribute.FONT, font, start, end)
            }
            val measurer = LineBreakMeasurer(
                attributed.iterator,
                BreakIterator.getLineInstance(locale),
                AwtFaceCache.renderContext
            )
            while (measurer.position < paragraph.length) {
                val start = measurer.position
                val end = measurer.nextOffset(maxWidth)
                if (end <= start) break
                if (start > 0) out.append('\n')
                out.append(paragraph, start, end)
                measurer.position = end
            }
        }
        return out.toString()
    }

    private inline fun forEachFontRun(
        text: String, fontSize: Float, options: TextShapingOptions,
        visit: (FontFace, Font?, Int, Int) -> Unit
    ) {
        if (text.isEmpty()) return
        val preferred = options.preferredFont?.let { FontRepository.getFont(it) }
        val style = options.fontStyle.awtStyle()
        var i = 0
        var cp = text.codePointAt(i)
        var face = resolveFont(cp, preferred)
        while (i < text.length) {
            val start = i
            val current = face
            do {
                i += Character.charCount(cp)
                if (i == text.length) break
                cp = text.codePointAt(i)
                face = resolveFont(cp, preferred)
            } while (face === current)
            visit(current, AwtFaceCache.font(current.descriptor.identifier, fontSize, style), start, i)
        }
    }

    private fun resolveFont(cp: Int, preferred: FontFace?): FontFace =
        if (preferred != null && preferred.hasGlyph(cp)) preferred else FontRepository.getFont(cp)

    private fun lineAdvance(above: Float, below: Float, options: TextShapingOptions): Float =
        (above + below) * options.lineSpacingMultiplier + options.lineSpacingExtra

    internal fun defaultFontLineMetrics(fontSize: Float): FontLineMetrics =
        FontRepository.getFont(FontRepository.DEFAULT_FONT_ID).lineMetrics(fontSize)

    internal fun defaultLineMetrics(fontSize: Float): LineMetrics? {
        val font = AwtFaceCache.font(FontRepository.DEFAULT_FONT_ID, fontSize) ?: return null
        return font.getLineMetrics(" ", AwtFaceCache.renderContext)
    }

    private fun fallbackAdvance(text: String, fontSize: Float): Float {
        val font = AwtFaceCache.font(FontRepository.DEFAULT_FONT_ID, fontSize) ?: return 0f
        return font.getStringBounds(text, AwtFaceCache.renderContext).width.toFloat()
    }

    private fun FontStyle.awtStyle(): Int = when (this) {
        FontStyle.NORMAL -> Font.PLAIN
        FontStyle.BOLD -> Font.BOLD
        FontStyle.ITALIC -> Font.ITALIC
        FontStyle.BOLD_ITALIC -> Font.BOLD or Font.ITALIC
    }
}
