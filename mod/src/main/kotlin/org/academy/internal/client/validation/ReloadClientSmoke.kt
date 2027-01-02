package org.academy.internal.client.validation

import com.google.gson.Gson
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.textures.GpuTextureView
import net.minecraft.client.Minecraft
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraft
import org.academy.api.client.gui.command.ImageDrawCommand
import org.academy.api.client.gui.dsl.image
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.dsl.text
import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.frame.UiFrameAccounting
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.render.UiRecording
import org.academy.api.client.gui.render.UploadResult
import org.academy.api.client.gui.screen.ScreenFrames
import org.academy.api.client.gui.text.atlas.AtlasManager
import org.academy.api.client.gui.text.atlas.AtlasPage
import org.academy.api.client.gui.text.font.FontRepository
import org.academy.api.client.gui.text.glyph.bitmap.GlyphStrikeCache
import org.academy.api.client.gui.text.shape.ShapingCache
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.resources.R
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture

class ReloadClientSmoke {
    private data class Sample(
        val round: Int, val frame: Long, val resource: Long, val shaping: Long,
        val pages: Int, val bytes: Long, val faces: Int, val frames: UiFrameAccounting.Snapshot,
        val emptyEntries: Int, val emptyHits: Long, val emptyRasters: Long
    )

    private val mc = Minecraft.getInstance()
    private val logger = AcademyCraft.getLogger()
    private val icon = R.textures.gui.app.music.icon
    private val frames = ScreenFrames()
    private val samples = mutableListOf<Sample>()
    private val captures = mutableMapOf<Int, IntArray>()
    private val cleared = mutableSetOf<Int>()
    private lateinit var context: UiContext
    private lateinit var target: TextureTarget
    private lateinit var output: GpuTextureView
    private lateinit var root: FrameLayoutWidget
    private lateinit var oldFonts: List<ByteArray>
    private lateinit var oldPages: List<AtlasPage>
    private var artworkInvalidations = 0L
    private var retired = 0
    private var round = 0
    private var reload: CompletableFuture<Void>? = null
    private var prewarm: CompletableFuture<Void>? = null
    private var deadline = 0L

    private fun start() {
        check(mc.level == null && Path.of("").toAbsolutePath().endsWith("build/ui-smoke/reload"))
        context = UiContext().apply { onInvalidated = frames::invalidatePending }
        target = TextureTarget("Reload", 128, 64, GpuFormat.RGBA8_UNORM, null)
        output = checkNotNull(target.colorTextureView)
        root = FrameLayoutWidget().apply {
            image(icon) { lp { size(24f, 24f) } }
            text("H O") {
                lp { size(32f, 24f).marginLeft(32f) }
                textSize = 10f
            }
            dispatchAttached()
        }
        deadline = System.nanoTime() + 60_000_000_000L
    }

    @SubscribeEvent
    fun afterRender(@Suppress("unused") event: RenderFrameEvent.Post) {
        if (!::root.isInitialized) {
            if (!mc.isGameLoadFinished || mc.gui.overlay() != null) return
            start()
        }
        check(System.nanoTime() < deadline) { "Reload timeout round=$round frames=${frames.snapshot()}" }
        if (round > ROUNDS) {
            if (!output.isClosed || !output.texture().isClosed || captures.size != round || cleared.size != ROUNDS) return
            verify()
            NeoForge.EVENT_BUS.unregister(this)
            mc.stop()
            return
        }
        reload?.let {
            if (!it.isDone) return
            it.join()
        }
        if (mc.gui.overlay() != null) return
        if (prewarm == null) {
            val executor = FontRepository.glyphExecutor
            prewarm = CompletableFuture.runAsync({}, executor).thenRunAsync({}, executor)
            return
        }
        val ready = checkNotNull(prewarm)
        if (!ready.isDone) return
        ready.join()
        if (round > 0) {
            if (oldPages.any { !it.textureView.isClosed || !it.texture.isClosed }) return
            check(oldFonts.all { FontRepository.faceCount(it) == 0 })
            retired += oldPages.size
            check(ShapingCache.generation > samples.last().shaping)
            check(frames.snapshot().outstanding == 1) { "Pending packet survived: ${frames.snapshot()}" }
            submit(UploadResult.STALE)
            read(round, true)
        }
        draw()
        if (round++ == ROUNDS) {
            GlyphStrikeCache.emptyStrikes.clear()
            root.dispatchDetached()
            context.close()
            context.close()
            frames.finishFrame()
            UiContext.retire(target::destroyBuffers)
            return
        }
        frames.publish(record())
        val referenced = record()
        frames.publish(referenced)
        check(frames.reference(referenced) { true })
        frames.publish(record())
        check(frames.snapshot().outstanding == 2)
        prewarm = null
        deadline = System.nanoTime() + 60_000_000_000L
        reload = mc.reloadResourcePacks()
    }

    private fun record(): UiRecording = checkNotNull(
        context.record(
            root, 0.0, 0.0, 0f, 64f, 32f, 2f, 128, 64, surfaceId = "reload", rootId = "persistent"
        )
    )

    private fun submit(expected: UploadResult) {
        frames.submit { packet ->
            context.submit(target, true, packet).also { check(it == expected) { "Round $round: $it != $expected" } }
        }
        check(frames.snapshot().outstanding == 0)
    }

    private fun draw() {
        val empty = GlyphStrikeCache.emptyStrikes
        check(empty.size == 0) { "Round $round retained ${empty.size} empty strikes" }
        if (round < ROUNDS) pressure()
        val packet = record()
        check(packet.resourceGeneration == round.toLong() + artworkInvalidations) { "Round $round resource ${packet.resourceGeneration}" }
        val image = packet.commands.map { it.command }.filterIsInstance<ImageDrawCommand>().single()
        val view = image.textures.single().view
        check(!view.isClosed && view === UiEnvironment.get().loadTexture(icon)) { "Stale icon in round $round" }
        frames.publish(packet)
        check(frames.reference(packet) { true })
        val recorder = UiSampleWindow.Recorder(null)
        context.cacheEmptyGlyphs = round != 0
        ScopedValue.where(UiSampleWindow.active, recorder).run { submit(UploadResult.CONSUMED) }
        val hits = recorder.counters.getOrDefault("bitmapEmptyHits", 0L)
        val rasters = recorder.counters.getOrDefault("bitmapEmptyRasters", 0L)
        check(hits + rasters == 1L && (hits == 1L) == (round in 1 until ROUNDS)) { "Round $round: ${recorder.counters}" }
        check(empty.size == if (round < ROUNDS) 512 else 1)
        read(round, false)
        oldFonts = FontRepository.searchOrder().map(FontRepository::bytes)
        val bitmap = checkNotNull(AtlasManager.bitmapIfPresent()).getPages()
        val msdf = AtlasManager.msdfAtlases().values.flatMap { it.getPages() }
        check(bitmap.isNotEmpty() && msdf.isNotEmpty())
        oldPages = bitmap + msdf
        check(oldPages.all { !it.textureView.isClosed && !it.texture.isClosed })
        val bytes = oldPages.sumOf { it.size.toLong() * it.size * if (it.format == GpuFormat.R8_UNORM) 1 else 4 }
        val sample = Sample(
            round,
            UiFrame.currentFrameId,
            packet.resourceGeneration,
            ShapingCache.generation,
            oldPages.size,
            bytes,
            oldFonts.sumOf(FontRepository::faceCount),
            frames.snapshot(),
            empty.size,
            hits,
            rasters
        )
        samples += sample
        logger.info("UI_RELOAD {}", sample)
    }

    private fun pressure() {
        val font = FontRepository.getFont(FontRepository.DEFAULT_FONT_ID)
        val space = font.glyphIndex(' '.code)
        val strikes = GlyphStrikeCache.size()
        val empty = GlyphStrikeCache.emptyStrikes
        val recorder = UiSampleWindow.Recorder(null)
        fun request(index: Int) {
            val size = 8f + (index / 16) * 0.25f
            check(GlyphStrikeCache.getGlyph(font, space, size, index % 4, index / 4 % 4) == null)
        }
        ScopedValue.where(UiSampleWindow.active, recorder).run {
            GlyphStrikeCache.withEmptyCache(true) {
                repeat(1024) {
                    request(it)
                    check(empty.size == minOf(it + 1, 512))
                }
                request(1023)
                request(512)
                request(0)
                request(512)
                request(0)
            }
        }
        check(GlyphStrikeCache.size() == strikes && empty.size == 512)
        check(recorder.counters["bitmapEmptyRasters"] == 1026L && recorder.counters["bitmapEmptyHits"] == 3L) {
            "Round $round: ${recorder.counters}"
        }
    }

    private fun read(index: Int, clear: Boolean) {
        readUiPixels(target, 128, 64) { image ->
            val pixels = image.pixels
            if (clear) {
                check(pixels.all { it == 0 } && cleared.add(index)) { "Stale output in round $index" }
            } else {
                check(captures.put(index, pixels) == null)
                if (index == 0 || index == ROUNDS) image.writeToFile(Path.of("reload-$index.png"))
            }
        }
    }

    private fun verify() {
        Files.newBufferedWriter(Path.of("reload.json")).use { Gson().toJson(samples, it) }
        val base = captures.getValue(0)
        check(base.indices.any { it % 128 < 48 && base[it] != 0 })
        check(base.indices.any { it % 128 >= 64 && base[it] != 0 })
        for ((index, pixels) in captures) {
            val diff = base.indices.firstOrNull { base[it] != pixels[it] }
            check(diff == null) { "Round $index differs at $diff" }
        }
        val stats = frames.snapshot()
        check(stats == UiFrameAccounting.Snapshot(4 * ROUNDS + 1, ROUNDS + 1, ROUNDS, 2 * ROUNDS, 0, 0)) { "$stats" }
        check(samples.last().bytes <= samples.first().bytes && samples.last().faces <= samples.first().faces)
        logger.info(
            "UI_RELOAD_SMOKE_PASSED rounds={} readbacks={} retired={} stats={}",
            ROUNDS, captures.size + cleared.size, retired, stats
        )
    }

    private companion object {
        const val ROUNDS = 20
    }
}
