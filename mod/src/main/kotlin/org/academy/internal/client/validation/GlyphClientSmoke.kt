package org.academy.internal.client.validation

import com.google.gson.Gson
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.renderpearl.api.GpuFormat
import net.minecraft.client.Minecraft
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.common.NeoForge
import org.academy.AcademyCraft
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.dsl.text
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.frame.UiSampleWindow
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.render.RenderMode
import org.academy.api.client.gui.render.UiContext
import org.academy.api.client.gui.render.UploadResult
import org.academy.api.client.gui.text.PreparedFonts
import org.academy.api.client.gui.text.atlas.AtlasManager
import org.academy.api.client.gui.text.atlas.AtlasPage
import org.academy.api.client.gui.text.atlas.GlyphSignal
import org.academy.api.client.gui.text.atlas.GlyphStatus
import org.academy.api.client.gui.text.font.FontRepository
import org.academy.api.client.gui.text.glyph.msdf.MsdfGlyphCache
import org.academy.api.client.gui.text.model.GlyphKind
import org.academy.api.client.gui.text.record.TextBlobRecord
import org.academy.api.client.gui.text.shape.ShapingCache
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.TextWidget
import org.academy.api.client.render.Render
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import kotlin.math.abs

class GlyphClientSmoke {
    private enum class Step(val px: Int, val kind: GlyphKind) {
        REVEAL(33, GlyphKind.MSDF),
        SMALL(32, GlyphKind.BITMAP),
        UPLOAD(33, GlyphKind.BITMAP),
        READY(33, GlyphKind.MSDF),
        BACK(32, GlyphKind.BITMAP),
        SHIFT(32, GlyphKind.BITMAP),
        REUSE(32, GlyphKind.BITMAP)
    }

    private class Root(val name: String, mode: RenderMode) : AutoCloseable {
        val context = UiContext().apply { renderMode = mode }
        val tree = FrameLayoutWidget().apply { dispatchAttached() }
        lateinit var label: TextWidget
        val targets = listOf(32, 33).associateWith { px ->
            TextureTarget("Glyph-$name-$px", px * 4, px * 2, GpuFormat.RGBA8_UNORM, null)
        }

        fun reset() {
            tree.apply {
                label = text("HO", "title") {
                    lp {
                        widthMode(SizeMode.WRAP_CONTENT)
                        height(16f)
                    }

                    textSize = 8f
                }
            }
        }

        override fun close() {
            tree.dispatchDetached()
            context.close()
            targets.values.forEach { UiContext.retire(it::destroyBuffers) }
        }
    }

    private data class Sample(
        val frame: Long, val round: Int, val step: Step, val root: String, val px: Int,
        val version: Long, val generation: Long, val width: Float, val baseline: Float,
        val kind: GlyphKind, val instances: Int, val counts: Map<String, Long>,
        val stages: Map<UiSampleWindow.Stage, Long>
    )

    private val mc = Minecraft.getInstance()
    private val logger = AcademyCraft.getLogger()
    private val font = FontRepository.DEFAULT_FONT_ID
    private val alternate = font.withPath("fonts/wqy-microhei-modified.ttf")
    private val tasks = ArrayDeque<Runnable>()
    private val samples = mutableListOf<Sample>()
    private val captures = mutableMapOf<String, IntArray>()
    private val retired = mutableListOf<AtlasPage>()
    private lateinit var prewarm: CompletableFuture<Void>
    private lateinit var roots: List<Root>
    private lateinit var cache: MsdfGlyphCache
    private lateinit var original: ByteArray
    private lateinit var replacement: ByteArray
    private var round = 0
    private var stepIndex = 0
    private var frames = 0
    private var peakRetiredBytes = 0L
    private var lateGlyph = -1

    @SubscribeEvent
    fun afterRender(@Suppress("unused") event: RenderFrameEvent.Post) {
        if (!mc.isGameLoadFinished || mc.gui.overlay() != null) return
        check(++frames < 2400) { "Glyph smoke timed out: $round/$stepIndex, ${captures.size} readbacks" }
        if (!::prewarm.isInitialized) {
            check(mc.level == null && Path.of("").toAbsolutePath().endsWith("build/ui-smoke/glyphs"))
            val executor = FontRepository.glyphExecutor
            prewarm = CompletableFuture.runAsync({}, executor).thenRunAsync({}, executor)
            return
        }
        if (!prewarm.isDone) return
        if (!::roots.isInitialized) {
            prewarm.join()
            original = FontRepository.bytes(font)
            replacement = FontRepository.bytes(alternate)
            roots = listOf(Root("A", RenderMode.NORMAL), Root("B", RenderMode.REFERENCE))
            roots.first().reset()
            publish(original)
            startRound()
            return
        }
        if (round == ROUNDS) {
            if (captures.size != samples.size || retired.any { !it.textureView.isClosed || !it.texture.isClosed }) return
            verify()
            logger.info(
                "UI_GLYPHS_SMOKE_PASSED rounds={} readbacks={} retired={} peakRetiredBytes={}",
                round, captures.size, retired.size, peakRetiredBytes
            )
            NeoForge.EVENT_BUS.unregister(this)
            mc.stop()
            return
        }

        val step = Step.entries[stepIndex]
        val frame = UiFrame.currentFrameId
        check(samples.isEmpty() || frame == samples.last().frame + 1)
        check(GlyphSignal.version == if (step < Step.READY) 1L else 2L)
        if (step == Step.REVEAL && round > 0) {
            check(cache.atlas.glyphCount() == 1 && !cache.isReady(lateGlyph)) { "Late glyph published: $lateGlyph" }
        }
        check(cache.isReady(first) && cache.isReady(second) == (step >= Step.READY))
        if (step == Step.REUSE) roots.last().reset()
        val order = if (round % 2 == 0) roots else roots.reversed()
        draw(order.first(), step)
        if (step == Step.UPLOAD) {
            check(cache.getGlyph('O'.code) == null && tasks.size == 1)
            tasks.removeFirst().run()
            check(cache.atlas.status(second) == GlyphStatus.READY && cache.atlas.glyphCount() == 2)
            check(!cache.isReady(second))
        }
        draw(order.last(), step)
        check(tasks.isEmpty() && cache.isReady(second) == (step >= Step.READY))
        if (++stepIndex == Step.entries.size) finishRound()
    }

    private val first get() = FontRepository.getFont(font).glyphIndex('H'.code)
    private val second get() = FontRepository.getFont(font).glyphIndex('O'.code)

    private fun publish(bytes: ByteArray) {
        PreparedFonts().use { prepared ->
            prepared.read(setOf(font)) { bytes.copyOf() }
            prepared.publish()
        }
        check(FontRepository.bytes(font).contentEquals(bytes))
        check(GlyphSignal.version == 0L)
    }

    private fun startRound() {
        stepIndex = 0
        roots.last().reset()
        val atlas = AtlasManager.msdf(font, tasks::addLast)
        cache = MsdfGlyphCache.of(FontRepository.getFont(font))
        check(cache.atlas === atlas && first != second && first > 0 && second > 0)
        check(cache.getGlyph('H'.code) == null)
        tasks.removeFirst().run()
        check(atlas.glyphCount() == 1 && !cache.isReady(first))
    }

    private fun finishRound() {
        val old = cache.atlas
        val bytes = FontRepository.bytes(font)
        val bitmap = checkNotNull(AtlasManager.bitmapIfPresent()).getPages().single()
        val msdf = old.getPages().single()
        check(bitmap.format == GpuFormat.R8_UNORM && msdf.format == GpuFormat.RGBA8_UNORM)
        lateGlyph = FontRepository.getFont(font).glyphIndex('Z'.code)
        check(FontRepository.faceCount(bytes) == 3 && cache.getGlyph('Z'.code) == null)
        val late = tasks.removeFirst()
        round++
        publish(if (round % 4 < 2) original else replacement)
        check(FontRepository.faceCount(bytes) == 0 && old.pageCount() == 0)
        check(!bitmap.textureView.isClosed && !msdf.textureView.isClosed)
        retired.addAll(listOf(bitmap, msdf))
        val pendingBytes = retired.filterNot { it.texture.isClosed }.sumOf {
            it.size.toLong() * it.size * if (it.format == GpuFormat.R8_UNORM) 1 else 4
        }
        peakRetiredBytes = maxOf(peakRetiredBytes, pendingBytes)
        if (round < ROUNDS) startRound() else roots.forEach(Root::close)
        late.run()
        check(tasks.isEmpty() && old.glyphCount() == 0 && old.pageCount() == 0)
        check(GlyphSignal.version == 0L && FontRepository.faceCount(bytes) == 0)
    }

    private fun draw(root: Root, step: Step) {
        val scale = step.px / 8f
        val target = root.targets.getValue(step.px)
        val key = "$round-$step-${root.name}"
        val recorder = UiSampleWindow.Recorder(null)
        var instances = 0
        recorder.onDraw = { call ->
            val msdf = step.kind == GlyphKind.MSDF
            val pages = if (msdf) cache.atlas.getPages() else checkNotNull(AtlasManager.bitmapIfPresent()).getPages()
            val pipeline = if (msdf) Render.RenderPipelines.MSDF_TEXT else Render.RenderPipelines.BITMAP_TEXT
            check(call.pipeline === pipeline && call.textures.single().view === pages.single().textureView) {
                "$key: expected ${step.kind}, got ${call.pipeline}"
            }
            instances += call.instanceCount
        }
        root.label.revealCodeUnits = if (step == Step.REVEAL) 1 else 2
        root.label.translationX = if (step >= Step.SHIFT) 0.125f else 0f
        ScopedValue.where(UiSampleWindow.active, recorder).run {
            val packet = checkNotNull(
                root.context.record(
                    root.tree, 0.0, 0.0, 0f, 32f, 16f, scale, target.width, target.height,
                    surfaceId = "glyphs", rootId = root.name
                )
            )
            val text = packet.commands.single().command as TextBlobRecord
            check(text.contentScale == 1f && text.fontSize == 8f)
            check(root.context.submit(target, true, packet) == UploadResult.CONSUMED)
        }
        check(instances == root.label.revealCodeUnits) { "$key: $instances glyphs" }
        val blob = ShapingCache.blob("HO", 8f)
        check(blob.runs.single().glyphIndices.contentEquals(intArrayOf(first, second)))
        check(root.label.width == blob.width) { "$key: measured ${root.label.width}, expected ${blob.width}" }
        val counts = recorder.counters
        val outcome = when (step) {
            Step.REVEAL, Step.SMALL -> "Cold"
            Step.UPLOAD, Step.BACK -> "ScaleChanged"
            Step.READY -> "GlyphChanged"
            Step.SHIFT -> "PhaseChanged"
            Step.REUSE -> if (root === roots.first()) "Hits" else "Cold"
        }
        check(counts["textExpand$outcome"] == 1L) { "$key: expected $outcome, got $counts" }
        if (step == Step.READY) check(UiSampleWindow.Stage.LAYOUT !in recorder.nanos)
        samples += Sample(
            UiFrame.currentFrameId, round, step, root.name, step.px, GlyphSignal.version, ShapingCache.generation,
            root.label.width, blob.lines.single().baselineY, step.kind, instances, counts, recorder.nanos
        )
        readUiPixels(target, target.width, target.height) { image ->
            if (captures.put(key, image.pixels) != null) error("Duplicate readback: $key")
            if (key.startsWith("0-") || key.startsWith("2-")) image.writeToFile(Path.of("$key.png"))
        }
    }

    private fun verify() {
        Files.newBufferedWriter(Path.of("glyphs.json")).use { Gson().toJson(samples, it) }
        check(samples.size == ROUNDS * Step.entries.size * roots.size && retired.size == 2 * ROUNDS)
        check(GlyphSignal.version == 0L && AtlasManager.msdfPageCount() == 0)
        check(samples.first().width != samples.first { it.round == 2 }.width)
        for (sample in samples) {
            val key = "${sample.round}-${sample.step}-${sample.root}"
            val pixels = captures.getValue(key)
            val base = if (sample.round % 4 < 2) 0 else 2
            val metrics = samples.first { it.round == base }
            check(sample.width == metrics.width && sample.baseline == metrics.baseline) { "$key: metrics changed" }
            val control = when (sample.step) {
                Step.BACK -> Step.SMALL
                Step.REUSE -> Step.SHIFT
                else -> sample.step
            }
            val expected = captures.getValue("$base-$control-B")
            val width = 4 * sample.px
            val firstDiff = pixels.indices.firstOrNull { pixels[it] != expected[it] }
            if (firstDiff != null) {
                NativeImage(width, 2 * sample.px, false).use { image ->
                    for (i in pixels.indices) {
                        image.setPixel(i % width, i / width, if (pixels[i] == expected[i]) 0 else 0xffff0000.toInt())
                    }
                    image.writeToFile(Path.of("$key-diff.png"))
                }
                error(
                    "$key at (${firstDiff % width},${firstDiff / width}): " +
                            "expected ${expected[firstDiff].toHexString()}, got ${pixels[firstDiff].toHexString()}"
                )
            }
            check(pixels.any { it ushr 24 > 128 } && pixels.last() == 0) { "$key: missing ink or background" }
        }
        for (base in listOf(0, 2)) {
            val reveal = captures.getValue("$base-REVEAL-B")
            val ready = captures.getValue("$base-READY-B")
            val fallback = captures.getValue("$base-UPLOAD-B")
            check(ready.indices.count { ready[it] != 0 && reveal[it] == 0 } > 50)
            check(ready.indices.all { reveal[it] == 0 || reveal[it] == ready[it] })
            check(abs(center(ready, 132) - center(fallback, 132)) < 1.0)
            val shift =
                center(captures.getValue("$base-SHIFT-B"), 128) - center(captures.getValue("$base-SMALL-B"), 128)
            check(abs(shift - 0.5) < 0.1) { "Unexpected bitmap phase: $shift" }
            val sample = samples.first { it.round == base }
            logger.info("UI_GLYPHS round={} width={} baseline={} shift={}", base, sample.width, sample.baseline, shift)
        }
    }

    private fun center(pixels: IntArray, width: Int): Double =
        pixels.indices.sumOf { (it % width) * (pixels[it] ushr 24) }.toDouble() / pixels.sumOf { it ushr 24 }

    private companion object {
        const val ROUNDS = 20
    }
}
