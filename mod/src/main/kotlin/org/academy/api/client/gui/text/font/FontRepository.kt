package org.academy.api.client.gui.text.font

import org.academy.api.common.util.ScopedBinding
import net.minecraft.resources.ResourceLocation
import org.academy.AcademyCraft
import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.text.atlas.AtlasManager
import org.academy.api.client.gui.text.glyph.bitmap.BitmapFacePool
import org.academy.api.client.gui.text.glyph.bitmap.GlyphStrikeCache
import org.academy.api.client.gui.text.glyph.msdf.MsdfGlyphCache
import org.academy.api.client.gui.text.shape.ShapingCache
import org.lwjgl.system.MemoryStack
import org.lwjgl.util.freetype.FT_Face
import org.lwjgl.util.freetype.FreeType
import java.lang.Long.toHexString
import java.util.*
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

private val LOGGER = AcademyCraft.getLogger()

object FontRepository {
    val DEFAULT_FONT_ID: ResourceLocation = AcademyCraft.academy("fonts/source-sans-3-regular.otf")

    val glyphExecutor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "AcademyCraft-MSDF-Generator").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 1
        }
    }

    @Volatile
    private var loadedFonts: Map<ResourceLocation, FontFace> = emptyMap()
    private val library: Long
    private val libraryLock = Any()
    private val sources = IdentityHashMap<FT_Face, FontBytes>()

    @Volatile
    private var fontSearchOrder: List<ResourceLocation> = emptyList()

    @Volatile
    private var charToFontCache = ConcurrentHashMap<Int, ResourceLocation>()
    private val resolutionCount = AtomicLong()
    private val fallbackCount = AtomicLong()

    @Volatile
    private var fontsReady: Boolean = false

    init {
        MemoryStack.stackPush().use { stack ->
            val pp = stack.mallocPointer(1)
            if (FreeType.FT_Init_FreeType(pp) != 0) throw RuntimeException("Failed to initialize FreeType")
            library = pp.get(0)
        }
        LOGGER.info("[FontRepository] FreeType initialized (library=0x{})", toHexString(library))
    }

    fun isFontsReady(): Boolean = fontsReady

    private val preparing = ScopedBinding.newInstance<() -> Boolean>()

    internal fun prepareLayout(valid: () -> Boolean, layout: () -> Unit) {
        ScopedBinding.where(preparing, valid).run { layout() }
    }

    internal fun checkLayout() {
        if (preparing.isBound && !preparing.get()()) throw CancellationException()
    }

    internal fun searchOrder(): List<ResourceLocation> = fontSearchOrder.toList()

    @Synchronized
    fun setFontSearchOrder(availableFonts: List<ResourceLocation>) {
        val order = (listOf(DEFAULT_FONT_ID) + availableFonts).distinct()
        if (order == fontSearchOrder) return
        fontSearchOrder = order
        charToFontCache = ConcurrentHashMap()
        fontsReady = order.all { it in loadedFonts }
        ShapingCache.clear()
    }

    fun getFont(identifier: ResourceLocation): FontFace {
        loadedFonts[identifier]?.let { return it }
        if (preparing.isBound) throw CancellationException()
        return synchronized(this) { loadedFonts[identifier] ?: loadFont(identifier) }
    }

    @Synchronized
    fun loadFont(identifier: ResourceLocation): FontFace {
        val bytes = UiEnvironment.get().openResource(identifier.namespace, identifier.path)?.use { it.readAllBytes() }
            ?: error("Font resource not found: $identifier")
        val font = prepare(identifier, bytes)
        if (identifier in loadedFonts) {
            replace(loadedFonts + (identifier to font), fontSearchOrder)
        } else {
            loadedFonts = loadedFonts + (identifier to font)
            if (identifier in fontSearchOrder) {
                charToFontCache = ConcurrentHashMap()
                fontsReady = fontSearchOrder.all { it in loadedFonts }
                ShapingCache.clear()
            }
        }
        return font
    }

    internal fun prepare(identifier: ResourceLocation, bytes: ByteArray): FontFace {
        val face = synchronized(libraryLock) {
            check(!glyphExecutor.isShutdown) { "Font repository is closed" }
            openFace(identifier, FontBytes(bytes))
        }
        try {
            return FontFace(identifier, face)
        } catch (failure: Throwable) {
            closeFace(face)
            throw failure
        }
    }

    @Synchronized
    internal fun replace(
        fonts: Map<ResourceLocation, FontFace>, order: List<ResourceLocation>, awt: AwtFaceCache.Faces = AwtFaceCache.Faces()
    ) {
        check(!glyphExecutor.isShutdown) { "Font repository is closed" }
        UiContext.invalidateAllResources()
        val previous = loadedFonts
        GlyphStrikeCache.clear()
        AtlasManager.retireBitmap()
        BitmapFacePool.clear()
        MsdfGlyphCache.clear()
        loadedFonts = fonts
        fontSearchOrder = order
        charToFontCache = ConcurrentHashMap()
        AwtFaceCache.publish(awt)
        fontsReady = order.isNotEmpty() && order.all { it in fonts }
        ShapingCache.clear()
        for ((id, face) in previous) {
            if (face !== fonts[id]) face.close()
        }
    }

    internal fun bytes(id: ResourceLocation): ByteArray {
        synchronized(libraryLock) { source(id)?.data }?.let { return it }
        if (preparing.isBound) throw CancellationException()
        return UiEnvironment.get().openResource(id.namespace, id.path)?.use { it.readAllBytes() }
            ?: error("Font resource not found: $id")
    }

    private fun source(id: ResourceLocation): FontBytes? = loadedFonts[id]?.let { sources[it.face] }

    internal fun faceCount(bytes: ByteArray): Int = synchronized(libraryLock) {
        sources.values.count { it.data === bytes }
    }

    fun newFace(identifier: ResourceLocation): FT_Face = synchronized(libraryLock) {
        check(!glyphExecutor.isShutdown) { "Font repository is closed" }
        openFace(identifier, checkNotNull(source(identifier)) { "Font bytes are not prepared: $identifier" })
    }

    private fun openFace(identifier: ResourceLocation, source: FontBytes): FT_Face {
        val buffer = source.retain()
        try {
            MemoryStack.stackPush().use { stack ->
                val pp = stack.mallocPointer(1)
                check(FreeType.FT_New_Memory_Face(library, buffer, 0, pp) == FreeType.FT_Err_Ok) {
                    "Failed to load font face: $identifier"
                }
                val face = FT_Face.create(pp.get(0))
                sources[face] = source
                return face
            }
        } catch (failure: Throwable) {
            source.release()
            throw failure
        }
    }

    fun closeFace(face: FT_Face) {
        synchronized(libraryLock) {
            val source = sources.remove(face) ?: return
            FreeType.FT_Done_Face(face)
            source.release()
            if (glyphExecutor.isShutdown && sources.isEmpty()) FreeType.FT_Done_FreeType(library)
        }
    }

    fun getFont(c: Int): FontFace = resolveFontForChar(c)

    fun isFont(location: ResourceLocation): Boolean {
        val path = location.path
        return path.endsWith(".ttf") || path.endsWith(".otf") || path.endsWith(".ttc")
    }

    fun availableFontIds(): Set<ResourceLocation> = loadedFonts.keys.toSet()

    fun snapshot(): String {
        return buildString {
            append("fontsReady=").append(fontsReady)
            append(", order=").append(fontSearchOrder.toList())
            append(", loaded=").append(loadedFonts.keys.toList())
            append(", cachedCodepoints=").append(charToFontCache.size)
            append(", resolutions=").append(resolutionCount.get())
            append(", fallbacks=").append(fallbackCount.get())
        }
    }

    fun cachedResolutions(limit: Int = 64): List<Pair<String, ResourceLocation>> =
        charToFontCache.entries.take(limit).map { String.format("U+%04X", it.key) to it.value }

    private fun resolveFontForChar(c: Int): FontFace {
        if (!fontsReady) {
            resolutionCount.incrementAndGet()
            val id = findFontIdForChar(c)
            LOGGER.debug(
                "[FontRepository] resolve U+{} -> {} (NOT READY, uncached; order={}, loaded={})",
                String.format("%04X", c), id, fontSearchOrder.toList(), loadedFonts.keys.toList()
            )
            return getFont(id)
        }
        val fontId = charToFontCache.computeIfAbsent(c, ::findFontIdForChar)
        return getFont(fontId)
    }

    private fun findFontIdForChar(c: Int): ResourceLocation {
        for (id in fontSearchOrder) {
            val font = loadedFonts[id]
            if (font != null && font.hasGlyph(c)) return id
        }
        fallbackCount.incrementAndGet()
        if (!fontsReady) {
            val missing = fontSearchOrder.filter { it != DEFAULT_FONT_ID && loadedFonts[it] == null }
            LOGGER.warn(
                "[FontRepository] U+{} fell back to DEFAULT while fonts NOT READY (missing faces={}, order={}). " +
                        "This resolution is temporary and will be recomputed once fonts are ready.",
                String.format("%04X", c), missing, fontSearchOrder.toList()
            )
        } else {
            LOGGER.debug(
                "[FontRepository] U+{} has no glyph in any loaded font, falling back to DEFAULT",
                String.format("%04X", c)
            )
        }
        return DEFAULT_FONT_ID
    }

    @Synchronized
    fun close() {
        LOGGER.info("[FontRepository] closing: {}", snapshot())
        synchronized(libraryLock) {
            if (glyphExecutor.isShutdown) return
            GlyphStrikeCache.clear()
            loadedFonts.values.forEach(FontFace::close)
            loadedFonts = emptyMap()
            charToFontCache = ConcurrentHashMap()
            fontSearchOrder = emptyList()
            fontsReady = false
            AwtFaceCache.clear()
            ShapingCache.clear()
            glyphExecutor.shutdownNow()
            if (sources.isEmpty()) FreeType.FT_Done_FreeType(library)
        }
    }
}
