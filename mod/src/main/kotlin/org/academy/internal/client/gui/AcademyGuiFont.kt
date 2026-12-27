package org.academy.internal.client.gui

import com.mojang.blaze3d.font.GlyphInfo
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.font.FontSet
import net.minecraft.client.gui.font.glyphs.BakedGlyph
import net.minecraft.client.gui.font.glyphs.EmptyGlyph
import net.minecraft.network.chat.Style
import net.minecraft.resources.ResourceLocation
import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.text.font.FontRepository
import org.academy.api.client.gui.text.glyph.bitmap.GlyphStrikeCache
import org.academy.api.client.gui.text.shape.TextMeasurer
import org.academy.api.client.thread.runOnRenderThread
import org.academy.internal.common.gui.AcademyTextStyle

object AcademyGuiFont {
    private const val SIZE = 8f
    private const val BASELINE = 7.25f
    private var current: AcademyFontSet? = null
    private val font by lazy {
        val provider = Minecraft.getInstance().font as ProviderAccess
        Font({ name ->
            if (name == Style.DEFAULT_FONT) glyphs(provider.`academy$getFontSet`(name))
            else provider.`academy$getFontSet`(name)
        }, false)
    }

    @JvmStatic
    fun get(): Font = font

    @JvmStatic
    fun glyphs(fallback: FontSet): FontSet {
        val cached = current
        if (cached != null && cached.fallback === fallback) return cached
        return AcademyFontSet(fallback).also { current = it }
    }

    private class AcademyFontSet(val fallback: FontSet) :
        FontSet(Minecraft.getInstance().textureManager, AcademyTextStyle.FONT) {
        override fun getGlyphInfo(codePoint: Int, filterFishyGlyphs: Boolean): GlyphInfo {
            if (!FontRepository.isFontsReady() || FontRepository.getFont(codePoint).glyphIndex(codePoint) == 0) {
                return fallback.getGlyphInfo(codePoint, filterFishyGlyphs)
            }
            val width = TextMeasurer.measureWidth(Character.toString(codePoint), SIZE)
            return GlyphInfo.SpaceGlyphInfo { width }
        }

        override fun getGlyph(codePoint: Int): BakedGlyph {
            if (!FontRepository.isFontsReady()) return fallback.getGlyph(codePoint)
            val face = FontRepository.getFont(codePoint)
            val index = face.glyphIndex(codePoint)
            if (index == 0) return fallback.getGlyph(codePoint)
            return runOnRenderThread {
                val rasterSize = SIZE * UiEnvironment.get().guiScale
                val glyph = GlyphStrikeCache.getGlyph(face, index, rasterSize, 0, 0)
                    ?: return@runOnRenderThread EmptyGlyph.INSTANCE
                val unit = SIZE / glyph.rasterPx
                val left = glyph.bearingLeft * unit
                val top = BASELINE - glyph.bearingTop * unit
                BakedGlyph(
                    glyph.page.renderTypes(), glyph.u0, glyph.u1, glyph.v0, glyph.v1,
                    left, left + glyph.widthPx * unit, top, top + glyph.heightPx * unit
                )
            }
        }

        override fun getRandomGlyph(info: GlyphInfo): BakedGlyph = fallback.getRandomGlyph(info)

        override fun whiteGlyph(): BakedGlyph = fallback.whiteGlyph()
    }

    interface ProviderAccess {
        fun `academy$getFontSet`(name: ResourceLocation): FontSet
    }
}
