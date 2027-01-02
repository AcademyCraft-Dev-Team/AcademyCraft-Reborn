package org.academy.api.client.gui.text.glyph.msdf

import net.minecraft.resources.ResourceLocation
import org.academy.AcademyCraft
import org.academy.api.client.gui.UiFailures
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.text.atlas.*
import org.academy.api.client.gui.text.font.FontRepository
import org.academy.api.client.thread.RenderThread
import org.academy.api.client.thread.runOnRenderThread
import org.academy.nativebridge.msdf.MsdfGenerator
import org.lwjgl.util.freetype.FT_Face
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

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
    private val requests = ArrayDeque<Pair<Int, Int>>()
    private var scheduled = false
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
        glyphCache[glyphIndex]?.let {
            it.page.touch()
            return it
        }
        synchronized(this) {
            if (closed || requests.size >= MAX_PENDING) return null
            if (glyphStatuses.putIfAbsent(glyphIndex, GlyphStatus.PENDING) != null) return null
            requests.addLast(glyphIndex to codePoint)
            if (scheduled) return null
            scheduled = true
        }
        try {
            executor.execute(::generatePending)
        } catch (failure: RejectedExecutionException) {
            synchronized(this) {
                scheduled = false
                for ((index, _) in requests) glyphStatuses.remove(index, GlyphStatus.PENDING)
                requests.clear()
            }
            if (!closed) GlyphSignal.bump()
        }
        return null
    }

    private fun generatePending() {
        while (true) {
            val (glyphIndex, codePoint) = synchronized(this) {
                requests.removeFirstOrNull() ?: run {
                    scheduled = false
                    return
                }
            }
            try {
                val bitmap = synchronized(faceLock) {
                    if (closed) return
                    val face = msdfFace ?: FontRepository.newFace(fontId).also { msdfFace = it }
                    MsdfGenerator.rasterize(face, glyphIndex, codePoint, glyphSize, pxRange, pageSize - padding)
                }
                bitmap.use {
                    if (bitmap == null) {
                        finish(glyphIndex, GlyphStatus.READY)
                    } else if (!closed) {
                        runOnRenderThread {
                            if (!closed) {
                                upload(glyphIndex, bitmap)
                                finish(glyphIndex, GlyphStatus.READY)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                LOGGER.error("Failed to generate MSDF glyph index {} in font {}", glyphIndex, fontId, e)
                finish(glyphIndex, GlyphStatus.FAILED)
            } catch (e: LinkageError) {
                LOGGER.error("Failed to load MSDF generator", e)
                finish(glyphIndex, GlyphStatus.FAILED)
            }
        }
    }

    @Synchronized
    private fun finish(glyphIndex: Int, status: GlyphStatus) {
        if (closed) return
        glyphStatuses[glyphIndex] = status
        if (status == GlyphStatus.READY) {
            GlyphSignal.markReady(fontId, glyphIndex)
        } else {
            GlyphSignal.bump()
        }
    }

    @RenderThread
    private fun upload(glyphIndex: Int, bitmap: MsdfGenerator.Bitmap) {
        synchronized(pages) {
            if (closed) return
            val width = bitmap.width + padding
            val height = bitmap.height + padding
            require(width in 1..pageSize && height in 1..pageSize)
            for (page in pages) {
                val rect = page.reserve(width, height) ?: continue
                upload(glyphIndex, bitmap, page, rect)
                return
            }
            val page = AtlasPage(pageSize, "msdf_atlas_page_" + pages.size)
            try {
                upload(glyphIndex, bitmap, page, checkNotNull(page.reserve(width, height)))
                pages.add(page)
            } catch (failure: Throwable) {
                page.close()
                throw failure
            }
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

    internal fun evict(cold: Set<AtlasPage>) {
        synchronized(pages) {
            if (!pages.removeAll(cold)) return
            glyphCache.entries.removeIf { (index, glyph) ->
                if (glyph.page !in cold) return@removeIf false
                glyphStatuses.remove(index)
                GlyphSignal.forget(fontId, index)
                true
            }
        }
    }

    fun close(retire: Boolean = false) {
        synchronized(this) {
            if (closed) return
            closed = true
            requests.clear()
        }
        val failures = UiFailures()
        synchronized(faceLock) {
            msdfFace?.let { face -> failures.attempt { FontRepository.closeFace(face) } }
            msdfFace = null
        }
        synchronized(pages) {
            for (page in pages) {
                if (retire) UiContext.retire(page::close) else failures.attempt(page::close)
            }
            pages.clear()
            glyphCache.clear()
            glyphStatuses.clear()
        }
        failures.throwIfAny()
    }

    companion object {
        private const val MAX_PENDING = 1024
        private val LOGGER = AcademyCraft.getLogger()
    }
}
