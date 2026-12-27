package org.academy.api.client.gui.text.glyph.msdf

import net.minecraft.resources.ResourceLocation
import org.academy.AcademyCraft
import org.academy.nativebridge.msdf.MsdfGenerator
import org.academy.api.client.gui.text.atlas.*
import org.academy.api.client.gui.text.font.FontRepository
import org.academy.api.client.thread.RenderThread
import org.academy.api.client.thread.runOnRenderThread
import org.lwjgl.util.freetype.FT_Face
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor

class MsdfAtlas(
    private val fontId: ResourceLocation,
    private val pageSize: Int,
    private val glyphSize: Int,
    private val pxRange: Float,
    private val padding: Int,
    private val executor: Executor
) {
    constructor(fontId: ResourceLocation, pageSize: Int, glyphSize: Int, pxRange: Float, executor: Executor) :
            this(fontId, pageSize, glyphSize, pxRange, AtlasSpec.DEFAULT_ATLAS_PADDING, executor)

    private val pages = ArrayList<AtlasPage>()
    private val glyphCache = ConcurrentHashMap<Int, MsdfGlyph>()
    private val glyphStatuses = ConcurrentHashMap<Int, GlyphStatus>()
    private val faceLock = Any()
    private var msdfFace: FT_Face? = null
    @Volatile
    private var closed = false

    fun status(glyphIndex: Int): GlyphStatus =
        glyphStatuses.getOrDefault(glyphIndex, GlyphStatus.PENDING)

    fun getPages(): List<AtlasPage> = synchronized(pages) { pages.toList() }

    fun pageCount(): Int = synchronized(pages) { pages.size }

    fun glyphCount(): Int = glyphCache.size

    fun getOrGenerate(glyphIndex: Int, codePoint: Int): MsdfGlyph? {
        if (closed) return null
        glyphCache[glyphIndex]?.let { return it }
        if (glyphStatuses.putIfAbsent(glyphIndex, GlyphStatus.PENDING) != null) return null

        executor.execute {
            try {
                val bitmap = synchronized(faceLock) {
                    if (closed) return@execute
                    val face = msdfFace ?: FontRepository.newFace(fontId).also { msdfFace = it }
                    MsdfGenerator.rasterize(face, glyphIndex, codePoint, glyphSize, pxRange, pageSize - padding)
                }
                bitmap.use {
                    if (bitmap != null && !closed) {
                        runOnRenderThread { upload(glyphIndex, bitmap) }
                    }
                }
                finish(glyphIndex, GlyphStatus.READY)
            } catch (e: Exception) {
                LOGGER.error("Failed to generate MSDF glyph index {} in font {}", glyphIndex, fontId, e)
                finish(glyphIndex, GlyphStatus.FAILED)
            } catch (e: LinkageError) {
                LOGGER.error("Failed to load MSDF generator", e)
                finish(glyphIndex, GlyphStatus.FAILED)
            }
        }
        return null
    }

    private fun finish(glyphIndex: Int, status: GlyphStatus) {
        if (closed) return
        glyphStatuses[glyphIndex] = status
        GlyphSignal.bump()
    }

    @RenderThread
    private fun upload(glyphIndex: Int, bitmap: MsdfGenerator.Bitmap) {
        synchronized(pages) {
            if (closed) return
            val width = bitmap.width + padding
            val height = bitmap.height + padding
            for (page in pages) {
                val rect = page.reserve(width, height) ?: continue
                upload(glyphIndex, bitmap, page, rect)
                return
            }
            val page = AtlasPage(pageSize, "msdf_atlas_page_" + pages.size)
            pages.add(page)
            upload(glyphIndex, bitmap, page, checkNotNull(page.reserve(width, height)))
        }
    }

    @RenderThread
    private fun upload(glyphIndex: Int, bitmap: MsdfGenerator.Bitmap, page: AtlasPage, rect: AtlasRect) {
        page.upload(AtlasRect(rect.x, rect.y, bitmap.width, bitmap.height), bitmap.pixels)
        glyphCache[glyphIndex] = MsdfGlyph(
            page,
            rect.x.toFloat() / pageSize,
            rect.y.toFloat() / pageSize,
            (rect.x + bitmap.width).toFloat() / pageSize,
            (rect.y + bitmap.height).toFloat() / pageSize,
            bitmap.advance, bitmap.left, bitmap.bottom, bitmap.right, bitmap.top
        )
    }

    fun close() {
        closed = true
        synchronized(faceLock) {
            msdfFace?.let(FontRepository::closeFace)
            msdfFace = null
        }
        synchronized(pages) {
            pages.forEach(AtlasPage::close)
            pages.clear()
            glyphCache.clear()
            glyphStatuses.clear()
        }
    }

    companion object {
        private val LOGGER = AcademyCraft.getLogger()
    }
}
