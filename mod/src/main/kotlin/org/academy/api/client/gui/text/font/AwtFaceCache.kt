package org.academy.api.client.gui.text.font

import net.minecraft.resources.ResourceLocation
import org.academy.AcademyCraft
import java.awt.Font
import java.awt.font.FontRenderContext
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap

private val LOGGER = AcademyCraft.getLogger()

object AwtFaceCache {
    val renderContext: FontRenderContext = FontRenderContext(null, true, true)

    private data class SizedKey(val fontId: ResourceLocation, val millis: Int, val awtStyle: Int)

    private class Base(val bytes: ByteArray, val font: Font?)

    internal class Faces {
        private val bases = ConcurrentHashMap<ResourceLocation, Base>()
        private val sized = ConcurrentHashMap<SizedKey, Font>()

        fun prepare(fontId: ResourceLocation, bytes: ByteArray) {
            val previous = current.bases[fontId]
            if (previous?.font != null && previous.bytes.contentEquals(bytes)) {
                bases[fontId] = Base(bytes, previous.font)
            } else if (fontId == FontRepository.DEFAULT_FONT_ID) {
                bases[fontId] = load(fontId, bytes)
            }
        }

        fun font(fontId: ResourceLocation, size: Float, awtStyle: Int): Font? {
            val base = bases.getOrPut(fontId) { load(fontId, FontRepository.bytes(fontId)) }.font ?: return null
            val key = SizedKey(fontId, (size * 1000f).toInt(), awtStyle)
            return sized.getOrPut(key) {
                if (awtStyle == Font.PLAIN) base.deriveFont(size) else base.deriveFont(awtStyle, size)
            }
        }
    }

    @Volatile
    private var current = Faces()

    fun font(fontId: ResourceLocation, size: Float, awtStyle: Int = Font.PLAIN): Font? =
        current.font(fontId, size, awtStyle)

    private fun load(fontId: ResourceLocation, bytes: ByteArray): Base {
        val font = try {
            Font.createFont(Font.TRUETYPE_FONT, ByteArrayInputStream(bytes))
        } catch (e: Exception) {
            LOGGER.error("Failed to load AWT font {}", fontId, e)
            null
        }
        return Base(bytes, font)
    }

    internal fun publish(faces: Faces) {
        current = faces
    }

    fun clear() {
        current = Faces()
    }
}
