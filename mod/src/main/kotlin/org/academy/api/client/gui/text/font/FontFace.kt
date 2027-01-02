package org.academy.api.client.gui.text.font

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round
import net.minecraft.resources.ResourceLocation
import org.lwjgl.system.MemoryStack
import org.lwjgl.util.freetype.FT_Face
import org.lwjgl.util.freetype.FreeType

class FontFace(identifier: ResourceLocation, val face: FT_Face) {
    val descriptor: FontDescriptor = FontDescriptor(identifier, FontStyles.fromFreeType(face.style_flags().toInt()))

    val metrics: FontMetrics = FontMetrics(
        face.units_per_EM(),
        face.ascender(),
        face.descender(),
        face.height()
    )

    private val bboxTop: Long = face.bbox().yMax()
    private val bboxBottom: Long = face.bbox().yMin()

    private val lineMetricsCache = object : LinkedHashMap<Int, FontLineMetrics>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, FontLineMetrics>) = size > 256
    }
    private val glyphIndices = buildGlyphIndices()

    fun lineMetrics(fontSize: Float): FontLineMetrics {
        val key = (fontSize * 1000f).toInt()
        return synchronized(lineMetricsCache) { lineMetricsCache.getOrPut(key) { computeLineMetrics(fontSize) } }
    }

    private fun computeLineMetrics(fontSize: Float): FontLineMetrics {
        val upem = metrics.unitsPerEm.toFloat().takeIf { it > 0f } ?: 1f
        val scale = fontSize / upem
        val fTop = -bboxTop.toFloat() * scale
        val fAscent = -metrics.ascender.toFloat() * scale
        val fDescent = -metrics.descender.toFloat() * scale
        val fBottom = -bboxBottom.toFloat() * scale
        val fLeading = (metrics.lineHeight + metrics.descender - metrics.ascender) * scale
        return FontLineMetrics(
            top = -floor(fTop),
            ascent = -round(fAscent),
            descent = round(fDescent),
            bottom = ceil(fBottom),
            leading = round(fLeading)
        )
    }

    fun hasGlyph(character: Int): Boolean = glyphIndices.containsKey(character)

    fun glyphIndex(character: Int): Int = glyphIndices.get(character)

    fun close() {
        FontRepository.closeFace(face)
    }

    private fun buildGlyphIndices(): Int2IntOpenHashMap {
        val result = Int2IntOpenHashMap()
        MemoryStack.stackPush().use { stack ->
            val glyphIndex = stack.mallocInt(1)
            var character = FreeType.FT_Get_First_Char(face, glyphIndex)
            while (glyphIndex.get(0) != 0) {
                result.put(character.toInt(), glyphIndex.get(0))
                character = FreeType.FT_Get_Next_Char(face, character, glyphIndex)
            }
        }
        return result
    }
}
