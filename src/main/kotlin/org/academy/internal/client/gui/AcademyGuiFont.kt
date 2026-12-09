package org.academy.internal.client.gui

import com.mojang.blaze3d.font.GlyphInfo
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GlyphSource
import net.minecraft.client.gui.font.GlyphRenderTypes
import net.minecraft.client.gui.font.TextRenderable
import net.minecraft.client.gui.font.glyphs.BakedGlyph
import net.minecraft.client.gui.font.glyphs.BakedSheetGlyph
import net.minecraft.client.gui.font.glyphs.EffectGlyph
import net.minecraft.network.chat.FontDescription
import net.minecraft.network.chat.Style
import net.minecraft.util.RandomSource
import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.text.font.FontRepository
import org.academy.api.client.gui.text.glyph.bitmap.GlyphStrikeCache
import org.academy.api.client.gui.text.shape.TextMeasurer
import org.academy.api.client.thread.runOnRenderThread
import org.academy.internal.common.gui.AcademyTextStyle

/** Gives native GUI widgets the same font faces and rasterizer as Academy widgets. */
object AcademyGuiFont {
    private const val SIZE = 8f
    // Align Academy's glyph baseline with Minecraft's 9px lineHeight optical center (vanilla baseline = 7.0).
    private const val BASELINE = 7.25f
    private val renderTypes by lazy { GlyphRenderTypes.createForGrayscaleTexture(AcademyTextStyle.FONT.id()) }
    private val font by lazy {
        val provider = (Minecraft.getInstance().font as ProviderAccess).`academy$getProvider`()
        Font(object : Font.Provider {
            override fun glyphs(description: FontDescription): GlyphSource =
                if (description == FontDescription.DEFAULT) AcademyGuiFont.glyphs(provider) else provider.glyphs(description)

            override fun effect(): EffectGlyph = provider.effect()
        })
    }

    @JvmStatic
    fun get(): Font = font

    @JvmStatic
    fun glyphs(provider: Font.Provider): GlyphSource {
        val fallback = provider.glyphs(FontDescription.DEFAULT)
        return object : GlyphSource {
            override fun getGlyph(codePoint: Int): BakedGlyph {
                if (!FontRepository.isFontsReady()) return fallback.getGlyph(codePoint)
                val face = FontRepository.getFont(codePoint)
                val index = face.glyphIndex(codePoint)
                if (index == 0) return fallback.getGlyph(codePoint)
                val info = GlyphInfo.simple(TextMeasurer.measureWidth(Character.toString(codePoint), SIZE))
                return object : BakedGlyph {
                    override fun info(): GlyphInfo = info

                    override fun createGlyph(
                        x: Float, y: Float, color: Int, shadowColor: Int, style: Style,
                        boldOffset: Float, shadowOffset: Float
                    ): TextRenderable.Styled? = runOnRenderThread {
                        val rasterSize = SIZE * UiEnvironment.get().guiScale
                        val glyph = GlyphStrikeCache.getGlyph(face, index, rasterSize, 0, 0)
                            ?: return@runOnRenderThread null
                        val unit = SIZE / glyph.rasterPx
                        val left = glyph.bearingLeft * unit
                        val top = BASELINE - glyph.bearingTop * unit
                        BakedSheetGlyph(
                            info, renderTypes, glyph.page.textureView, glyph.u0, glyph.u1, glyph.v0, glyph.v1,
                            left, left + glyph.widthPx * unit, top, top + glyph.heightPx * unit
                        ).createGlyph(x, y, color, shadowColor, style, boldOffset, shadowOffset)
                    }
                }
            }

            override fun getRandomGlyph(random: RandomSource, codePoint: Int): BakedGlyph =
                fallback.getRandomGlyph(random, codePoint)
        }
    }

    interface ProviderAccess {
        fun `academy$getProvider`(): Font.Provider
    }
}
