package org.academy.api.client.gui.text.atlas

import net.minecraft.resources.ResourceLocation
import org.academy.api.client.gui.UiFailures
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.text.glyph.bitmap.BitmapAtlas
import org.academy.api.client.gui.text.glyph.msdf.MsdfAtlas
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor

object AtlasManager {
    @Volatile
    private var bitmapAtlas: BitmapAtlas? = null
    private val msdfAtlases = ConcurrentHashMap<ResourceLocation, MsdfAtlas>()

    private const val BITMAP_PAGES = 4
    private const val MSDF_PAGES = 4

    internal var generation = 0L
        private set

    internal fun <T> coldPages(pages: List<T>, budget: Int, frame: Long, lastUse: (T) -> Long): Set<T> {
        if (pages.size <= budget) return emptySet()
        return pages.asSequence().filter { lastUse(it) < frame - 1 }
            .sortedBy(lastUse).take(pages.size - budget).toSet()
    }

    internal fun trim(frame: Long) {
        val bitmap = bitmapAtlas
        val trimBitmap = (bitmap?.pageCount() ?: 0) > BITMAP_PAGES
        val trimMsdf = msdfPageCount() > MSDF_PAGES
        if (!trimBitmap && !trimMsdf) return
        val coldBitmap = if (trimBitmap && bitmap != null) {
            coldPages(bitmap.getPages(), BITMAP_PAGES, frame, AtlasPage::lastUse)
        } else emptySet()
        val coldMsdf = if (trimMsdf) {
            coldPages(msdfAtlases.values.flatMap { it.getPages() }, MSDF_PAGES, frame, AtlasPage::lastUse)
        } else emptySet()
        if (coldBitmap.isEmpty() && coldMsdf.isEmpty()) return
        generation++
        UiContext.invalidateAllResources()
        if (coldBitmap.isNotEmpty()) {
            bitmap?.evict(coldBitmap)
            org.academy.api.client.gui.text.glyph.bitmap.GlyphStrikeCache.evict(coldBitmap)
        }
        if (coldMsdf.isNotEmpty()) msdfAtlases.values.forEach { it.evict(coldMsdf) }
        for (page in coldBitmap + coldMsdf) UiContext.retire(page::close)
    }

    fun bitmap(): BitmapAtlas {
        val existing = bitmapAtlas
        if (existing != null) return existing
        synchronized(this) {
            val recheck = bitmapAtlas
            if (recheck != null) return recheck
            val created = BitmapAtlas.create()
            bitmapAtlas = created
            return created
        }
    }

    fun bitmapIfPresent(): BitmapAtlas? = bitmapAtlas

    @Synchronized
    internal fun retireBitmap() {
        val previous = bitmapAtlas ?: return
        bitmapAtlas = null
        UiContext.retire(previous::close)
    }

    fun msdfAtlases(): Map<ResourceLocation, MsdfAtlas> = HashMap(msdfAtlases)

    fun msdf(fontId: ResourceLocation, executor: Executor): MsdfAtlas =
        msdfAtlases.computeIfAbsent(fontId) {
            MsdfAtlas(
                it,
                AtlasSpec.DEFAULT_ATLAS_SIZE,
                AtlasSpec.DEFAULT_GLYPH_SIZE,
                AtlasSpec.DEFAULT_PX_RANGE,
                executor
            )
        }

    fun msdfPageCount(): Int = msdfAtlases.values.sumOf { it.pageCount() }

    fun closeMsdf(retire: Boolean = false) {
        val failures = UiFailures()
        for (atlas in msdfAtlases.values) failures.attempt { atlas.close(retire) }
        msdfAtlases.clear()
        failures.throwIfAny()
    }

    fun closeAll() {
        val failures = UiFailures()
        synchronized(this) {
            bitmapAtlas?.let { failures.attempt(it::close) }
            bitmapAtlas = null
        }
        failures.attempt { closeMsdf() }
        failures.throwIfAny()
    }
}
